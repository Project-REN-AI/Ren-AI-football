// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package matchsource_test

import (
	"bytes"
	"encoding/json/v2"
	"fmt"
	"net/http"
	"path/filepath"
	"strings"
	"testing"

	"github.com/testcontainers/testcontainers-go"
	"github.com/testcontainers/testcontainers-go/wait"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/matchsource"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const wireMockPort = "8080/tcp"

func TestSourceOverWireMock(t *testing.T) {
	t.Parallel()

	container, err := testcontainers.Run(t.Context(), testsupport.ComposeImage(t, "wiremock"),
		testcontainers.WithExposedPorts(wireMockPort),
		testcontainers.WithWaitStrategy(wait.ForHTTP("/__admin/mappings").WithPort(wireMockPort)))
	testcontainers.CleanupContainer(t, container)

	if err != nil {
		t.Fatalf("start wiremock: %v", err)
	}

	endpoint, err := container.PortEndpoint(t.Context(), wireMockPort, "http")
	if err != nil {
		t.Fatalf("resolve endpoint: %v", err)
	}

	source, err := matchsource.New(endpoint+"/catalog", endpoint+"/ingestion", contractsDir)
	if err != nil {
		t.Fatal(err)
	}

	fixture := &wireMockFixture{endpoint: endpoint, matches: map[domain.MatchID]*wireMockMatch{}}
	fixture.stub(t, `{"priority": 10, "request": {"urlPathPattern": "/catalog/matches/.*"}, "response": {"status": 404, "jsonBody": `+
		notFound("catalog.match-link-not-found").body+`}}`)

	testsupport.MatchSourceContract(t, source, fixture)

	t.Run("holds a MatchResultSource", func(t *testing.T) {
		results, err := matchsource.NewResults(endpoint+"/catalog", contractsDir)
		if err != nil {
			t.Fatal(err)
		}

		fixture.stub(t, `{"priority": 9, "request": {"urlPathPattern": "/catalog/matches/[^/]*"}, "response": {"status": 404, "jsonBody": `+
			notFound("catalog.match-not-found").body+`}}`)

		testsupport.MatchResultSourceContract(t, results, fixture)
	})

	t.Run("translates a whole synthetic Match", func(t *testing.T) {
		const whole domain.MatchID = "10000000-0000-4000-8000-000000000099"

		synthetic := testsupport.ShootoutMatch()

		fixture.Link(t, whole, "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d")
		fixture.ingest(t, whole, "events", string(synthetic.Events), true)
		fixture.ingest(t, whole, "three-sixty", string(synthetic.ThreeSixty), true)

		reading, err := source.LatestReading(t.Context(), whole)
		if err != nil {
			t.Fatal(err)
		}

		if events, err := source.MatchEvents(t.Context(), replay, reading); err != nil || len(events) != 78 {
			t.Errorf("MatchEvents() = %d events, %v, want 78", len(events), err)
		}
	})
}

type wireMockMatch struct {
	externalID int
	versions   map[string]int
}

type wireMockFixture struct {
	endpoint string
	matches  map[domain.MatchID]*wireMockMatch
}

const outage = "0f0f0f0f-0000-4000-8000-000000000000"

func (f *wireMockFixture) Link(t *testing.T, match domain.MatchID, player domain.PlayerID) {
	t.Helper()

	linked, known := f.matches[match]
	if !known {
		linked = &wireMockMatch{externalID: 9000000 + len(f.matches), versions: map[string]int{}}
		f.matches[match] = linked
	}

	synthetic := testsupport.ShootoutMatch()
	body := strings.NewReplacer("9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d", string(match), "9000001", fmt.Sprint(linked.externalID), "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d", string(player)).
		Replace(references(synthetic.HomeTeam, synthetic.AwayTeam))
	requireContract(t, "catalog", "MatchReferences", body)
	f.stub(t, fmt.Sprintf(`{"request": {"urlPath": "/catalog/matches/%s/references/statsbomb"}, "response": {"jsonBody": %s}}`, match, body))

	if known {
		return
	}

	for _, kind := range []string{"events", "three-sixty"} {
		requireContract(t, "ingestion", "RawRecordPage", emptyPage)
		f.stubPage(t, linked.externalID, kind, emptyPage)
	}
}

func (f *wireMockFixture) IngestEvents(t *testing.T, match domain.MatchID, count int) {
	t.Helper()

	events := make([]string, 0, count)
	for index := 1; index <= count; index++ {
		events = append(events, rawEvent(index, "Camera On"))
	}

	f.ingest(t, match, "events", "["+strings.Join(events, ",")+"]", true)
}

func (f *wireMockFixture) IngestFreezeFrames(t *testing.T, match domain.MatchID, index int) {
	t.Helper()

	f.ingest(t, match, "three-sixty", fmt.Sprintf(`[{"event_uuid": "00000000-0000-4000-8000-%012d", "visible_area": [], "freeze_frame": []}]`, index), true)
}

func (f *wireMockFixture) IngestFreezeFramesOfNoEvent(t *testing.T, match domain.MatchID) {
	t.Helper()

	f.ingest(t, match, "three-sixty", `[{"event_uuid": "00000000-0000-4000-8000-000000000999", "visible_area": [], "freeze_frame": []}]`, true)
}

func (f *wireMockFixture) IngestEventsOutsideSchema(t *testing.T, match domain.MatchID) {
	t.Helper()

	f.ingest(t, match, "events", `[{}]`, false)
}

func (f *wireMockFixture) IngestUnknownEventType(t *testing.T, match domain.MatchID) {
	t.Helper()

	f.ingest(t, match, "events", "["+rawEvent(1, "Drone On")+"]", true)
}

func (f *wireMockFixture) Finish(t *testing.T, match domain.MatchID, result domain.MatchResult) {
	t.Helper()

	body := `, "result": {"regularTime": ` + goalsBody(&result.RegularTime)
	if result.ExtraTime != nil {
		body += `, "extraTime": ` + goalsBody(result.ExtraTime)
	}

	if result.Penalties != nil {
		body += `, "penalties": ` + goalsBody(result.Penalties)
	}

	f.stubMatch(t, match, matchBody(match, "FINISHED", body+"}"))
}

func (f *wireMockFixture) Schedule(t *testing.T, match domain.MatchID) {
	t.Helper()

	f.stubMatch(t, match, matchBody(match, "SCHEDULED", ""))
}

func (f *wireMockFixture) stubMatch(t *testing.T, match domain.MatchID, body string) {
	t.Helper()

	requireContract(t, "catalog", "Match", body)
	f.stub(t, fmt.Sprintf(`{"request": {"urlPath": "/catalog/matches/%s"}, "response": {"jsonBody": %s}}`, match, body))
}

func goalsBody(goals *domain.Goals) string {
	return fmt.Sprintf(`{"home": %d, "away": %d}`, goals.Home, goals.Away)
}

func (f *wireMockFixture) Stop(t *testing.T) {
	t.Helper()

	f.stub(t, `{"id": "`+outage+`", "priority": 1, "request": {"urlPattern": "/(catalog|ingestion)/.*"},
		"response": {"fault": "CONNECTION_RESET_BY_PEER"}}`)
}

func (f *wireMockFixture) Start(t *testing.T) {
	t.Helper()

	f.admin(t, http.MethodDelete, "/__admin/mappings/"+outage, "")
}

func (f *wireMockFixture) ingest(t *testing.T, match domain.MatchID, kind, content string, passes bool) {
	t.Helper()

	ingested := f.matches[match]
	ingested.versions[kind]++
	version := ingested.versions[kind]

	record := fmt.Sprintf("%08d-0000-4000-8000-%012d", len(kind), ingested.externalID)
	validation := `{"passed": true}`

	if passes {
		requireOpenData(t, kind, content)
	} else {
		validation = `{"passed": false, "error": "/0: missing index"}`
	}

	body := strings.Replace(page(record, kind, version, validation), "9000001", fmt.Sprint(ingested.externalID), 1)
	requireContract(t, "ingestion", "RawRecordPage", body)
	f.stubPage(t, ingested.externalID, kind, body)

	encoded, err := json.Marshal(content)
	if err != nil {
		t.Fatal(err)
	}

	f.stub(t, fmt.Sprintf(`{"request": {"urlPath": "/ingestion/raw-records/%s/versions/%d/content"}, "response": {"body": %s}}`, record, version, encoded))
}

func (f *wireMockFixture) stubPage(t *testing.T, externalID int, kind, body string) {
	t.Helper()

	f.stub(t, fmt.Sprintf(`{"request": {"urlPath": "/ingestion/raw-records", "queryParameters": {"match": {"equalTo": "%d"}, "kind": {"equalTo": %q}}},
		"response": {"jsonBody": %s}}`, externalID, kind, body))
}

func (f *wireMockFixture) stub(t *testing.T, mapping string) {
	t.Helper()

	f.admin(t, http.MethodPost, "/__admin/mappings", mapping)
}

func (f *wireMockFixture) admin(t *testing.T, method, path, body string) {
	t.Helper()

	request, err := http.NewRequestWithContext(t.Context(), method, f.endpoint+path, bytes.NewBufferString(body))
	if err != nil {
		t.Fatal(err)
	}

	response, err := http.DefaultClient.Do(request)
	if err != nil {
		t.Fatal(err)
	}

	defer func() { _ = response.Body.Close() }()

	if response.StatusCode >= http.StatusBadRequest {
		t.Fatalf("%s %s = %d for %s", method, path, response.StatusCode, body)
	}
}

func rawEvent(index int, eventType string) string {
	return fmt.Sprintf(`{"id": "00000000-0000-4000-8000-%012d", "index": %d, "period": 1, "timestamp": "00:00:01.000", "minute": 0, "second": 1,
		"type": {"id": 5, "name": %q}, "possession": 1, "possession_team": {"id": 910000001, "name": "Aurora FC"},
		"play_pattern": {"id": 1, "name": "Regular Play"}, "player": {"id": 920000010, "name": "Ana Alves"}, "team": {"id": 910000001, "name": "Aurora FC"}}`, index, index, eventType)
}

func requireContract(t *testing.T, service, component, body string) {
	t.Helper()

	schema, err := contract.LoadComponent(filepath.Join(contractsDir, service, "openapi.yaml"), component)
	if err != nil {
		t.Fatal(err)
	}

	var document any
	if err := schema.Decode([]byte(body), &document); err != nil {
		t.Fatalf("the stub is outside contracts/%s: %v", service, err)
	}
}

func requireOpenData(t *testing.T, kind, content string) {
	t.Helper()

	schema, err := contract.LoadFile(filepath.Join(contractsDir, "statsbomb-open-data", kind+".schema.json"))
	if err != nil {
		t.Fatal(err)
	}

	var document any
	if err := schema.Decode([]byte(content), &document); err != nil {
		t.Fatalf("the stub is outside contracts/statsbomb-open-data: %v", err)
	}
}
