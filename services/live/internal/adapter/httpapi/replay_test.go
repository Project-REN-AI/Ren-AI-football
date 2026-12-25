// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi_test

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"maps"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	liveContractPath = "../../../../../contracts/live/openapi.yaml"

	webOrigin = "http://localhost:3000"
	knownHost = "localhost:8085"

	maxActive = 2

	linkedMatch   domain.MatchID  = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d"
	knownPlayer   domain.PlayerID = "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d"
	otherMatch    domain.MatchID  = "1a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d"
	linkedBody                    = `{"match": "` + string(linkedMatch) + `"}`
	firstReplay                   = "/replays/00000000-0000-4000-8000-000000000001"
	replayability                 = "/matches/" + string(linkedMatch) + "/replayability"
)

var access = httpapi.Access{WebOrigin: webOrigin, Hosts: []string{knownHost, "127.0.0.1:8085"}}

type world struct {
	matches *testsupport.FakeMatchSource
	store   *testsupport.FakeReplayStore
	events  *testsupport.FakeMatchEventStore
	clock   *testsupport.FakeClock
	ids     *testsupport.FakeReplayIDGenerator
	limit   int
}

func newWorld() *world {
	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 30, 0, 123_456_789, time.UTC))

	return &world{
		matches: testsupport.NewFakeMatchSource(),
		store:   testsupport.NewFakeReplayStore(clock),
		events:  testsupport.NewFakeMatchEventStore(clock),
		clock:   clock,
		ids:     &testsupport.FakeReplayIDGenerator{},
		limit:   maxActive,
	}
}

func (w *world) replays() *domain.Replays {
	return domain.NewReplays(w.matches, w.store, w.events, w.clock, w.ids, domain.NewRoster(w.store, w.clock, w.limit),
		domain.ReplayPlayer{Start: func(domain.ReplayID) {}, Discard: func(domain.ReplayID) {}, Command: w.obey})
}

func (w *world) obey(ctx context.Context, id domain.ReplayID, command domain.ReplayCommand) (domain.Replay, error) {
	replay, err := w.store.Get(ctx, id)
	if err != nil {
		return domain.Replay{}, err
	}

	obeyed, err := replay.Obey(command)
	if err != nil {
		return domain.Replay{}, err
	}

	return obeyed, w.store.SaveProgress(ctx, obeyed)
}

func worldWithLinkedMatch(t *testing.T) *world {
	t.Helper()

	world := newWorld()
	world.matches.Link(t, linkedMatch, knownPlayer)
	world.matches.IngestEvents(t, linkedMatch, 7)

	return world
}

func TestCreatesAReplayOfTheLatestVersions(t *testing.T) {
	t.Parallel()

	world := worldWithLinkedMatch(t)
	world.matches.IngestEvents(t, linkedMatch, 9)
	world.matches.IngestFreezeFrames(t, linkedMatch, 1)

	got := post(t, world, linkedBody)

	want := map[string]any{
		"id":              "00000000-0000-4000-8000-000000000001",
		"match":           string(linkedMatch),
		"state":           "PAUSED",
		"speed":           1.0,
		"totalEvents":     9.0,
		"versions":        map[string]any{"events": 2.0, "freezeFrames": 1.0},
		"hasFreezeFrames": true,
		"createdAt":       "2026-12-23T18:30:00.123Z",
		"expiresAt":       "2026-12-24T18:30:00.123Z",
	}
	assertJSON(t, got, http.StatusCreated, "Replay", want)

	if location := got.header.Get("Location"); location != firstReplay {
		t.Errorf("Location = %q, want %q", location, firstReplay)
	}

	assertJSON(t, get(t, world, firstReplay), http.StatusOK, "Replay", want)
}

func TestAReplayTellsWhetherAnyOfItsEventsHasAFreezeFrame(t *testing.T) {
	t.Parallel()

	noFrame := func(*testing.T, *world) {}
	frameOf := func(index int) func(*testing.T, *world) {
		return func(t *testing.T, w *world) { t.Helper(); w.matches.IngestFreezeFrames(t, linkedMatch, index) }
	}
	frameOfNoEvent := func(t *testing.T, w *world) { t.Helper(); w.matches.IngestFreezeFramesOfNoEvent(t, linkedMatch) }

	for name, tt := range map[string]struct {
		events   int
		ingest   func(*testing.T, *world)
		has      bool
		versions map[string]any
	}{
		"of its only event":             {1, frameOf(1), true, map[string]any{"events": 1.0, "freezeFrames": 1.0}},
		"of the first event among many": {7, frameOf(1), true, map[string]any{"events": 1.0, "freezeFrames": 1.0}},
		"of an event in the middle":     {7, frameOf(4), true, map[string]any{"events": 1.0, "freezeFrames": 1.0}},
		"of the last event among many":  {7, frameOf(7), true, map[string]any{"events": 1.0, "freezeFrames": 1.0}},
		"of no event":                   {7, frameOfNoEvent, false, map[string]any{"events": 1.0, "freezeFrames": 1.0}},
		"never ingested":                {7, noFrame, false, map[string]any{"events": 1.0}},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			world := newWorld()
			world.matches.Link(t, linkedMatch, knownPlayer)
			world.matches.IngestEvents(t, linkedMatch, tt.events)
			tt.ingest(t, world)

			created := post(t, world, linkedBody)

			want := maps.Clone(created.problem)
			want["hasFreezeFrames"], want["versions"] = tt.has, tt.versions

			assertJSON(t, created, http.StatusCreated, "Replay", want)
			assertJSON(t, get(t, world, firstReplay), http.StatusOK, "Replay", want)
		})
	}
}

func TestAReplayKeptWithoutKnowingOfItsFreezeFramesDoesNotTell(t *testing.T) {
	t.Parallel()

	want := documented(t, "/replays/{id}/pause", "200", "application/json", "obeyed")
	delete(want, "hasFreezeFrames")

	old := replayOf(t, want)
	old.State, old.HasFreezeFrames = domain.ReplayPaused, nil

	assertJSON(t, get(t, keeping(t, old), documentedPath), http.StatusOK, "Replay", want)
}

func TestCreatesAReplayAtEachSpeed(t *testing.T) {
	t.Parallel()

	for sent, want := range map[string]float64{"1": 1, "2": 2, "5": 5, "10": 10, "30": 30, "3e1": 30} {
		t.Run(sent, func(t *testing.T) {
			t.Parallel()

			world := worldWithLinkedMatch(t)

			for _, got := range []exchange{post(t, world, withSpeed(sent)), get(t, world, firstReplay)} {
				if got.problem["speed"] != want {
					t.Errorf("answer = %d %s, want the speed %v", got.status, got.body, want)
				}
			}
		})
	}
}

func withSpeed(speed string) string {
	return `{"match": "` + string(linkedMatch) + `", "speed": ` + speed + `}`
}

func TestANewVersionDoesNotChangeAReplay(t *testing.T) {
	t.Parallel()

	world := worldWithLinkedMatch(t)
	created := post(t, world, linkedBody)

	world.matches.IngestEvents(t, linkedMatch, 9)
	world.matches.IngestFreezeFrames(t, linkedMatch, 1)

	assertJSON(t, get(t, world, firstReplay), http.StatusOK, "Replay", created.problem)

	if versions, _ := created.problem["versions"].(map[string]any); versions["events"] != 1.0 || versions["freezeFrames"] != nil {
		t.Errorf("versions = %v, want version 1 of the events alone", versions)
	}
}

func TestAReplayExpiresOneDayAfterItsCreation(t *testing.T) {
	t.Parallel()

	world := worldWithLinkedMatch(t)
	post(t, world, linkedBody)

	world.clock.Advance(24*time.Hour - time.Second)

	if got := get(t, world, firstReplay); got.status != http.StatusOK {
		t.Errorf("GET a Replay one second before its end = %d, want %d", got.status, http.StatusOK)
	}

	world.clock.Advance(time.Second)

	assertProblemAt(t, get(t, world, firstReplay), http.StatusNotFound, "live.replay-not-found", firstReplay)
}

func TestAMatchThatCannotBeReplayedCreatesNothing(t *testing.T) {
	t.Parallel()

	for name, prepare := range map[string]func(*testing.T, *world){
		"not linked":             func(*testing.T, *world) {},
		"linked, without events": func(t *testing.T, w *world) { t.Helper(); w.matches.Link(t, linkedMatch, knownPlayer) },
		"with an unknown event": func(t *testing.T, w *world) {
			t.Helper()
			w.matches.Link(t, linkedMatch, knownPlayer)
			w.matches.IngestUnknownEventType(t, linkedMatch)
		},
		"with events off schema": func(t *testing.T, w *world) {
			t.Helper()
			w.matches.Link(t, linkedMatch, knownPlayer)
			w.matches.IngestEventsOutsideSchema(t, linkedMatch)
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			world := newWorld()
			prepare(t, world)

			assertProblemAt(t, post(t, world, linkedBody), http.StatusUnprocessableEntity, "live.match-not-replayable", "/replays")

			if kept := world.store.Len(); kept != 0 {
				t.Errorf("%d Replays were kept, want none", kept)
			}
		})
	}
}

func TestADependencyThatIsOutCreatesNothingAndLeavesItsCauseInTheLog(t *testing.T) {
	t.Parallel()

	for name, stop := range map[string]func(*world){
		"the source of the Matches": func(w *world) { w.matches.Stop(nil) },
		"the store of the Replays":  func(w *world) { w.store.Stop() },
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			world := worldWithLinkedMatch(t)
			stop(world)

			got := post(t, world, linkedBody)

			assertProblemAt(t, got, http.StatusServiceUnavailable, "common.dependency-unavailable", "/replays")
			assertHidden(t, got, "the dependency is out")
			assertLogLine(t, got, "WARN", "the dependency is out")

			if kept := world.store.Len(); kept != 0 {
				t.Errorf("%d Replays were kept, want none", kept)
			}
		})
	}
}

func TestACreationThatIsNotOneIsAnInvalidRequest(t *testing.T) {
	t.Parallel()

	const (
		matchError = "pointer /match"
		speedError = "pointer /speed"
	)

	for name, tt := range map[string]struct {
		contentType, body string
		want              []string
	}{
		"empty":                {"application/json", "", nil},
		"broken":               {"application/json", `{"match"`, nil},
		"not an object":        {"application/json", `["match"]`, nil},
		"null":                 {"application/json", `null`, nil},
		"a repeated member":    {"application/json", `{"match": "` + string(linkedMatch) + `", "match": "` + string(linkedMatch) + `"}`, nil},
		"too large":            {"application/json", linkedBody + strings.Repeat(" ", 1<<20), nil},
		"no match":             {"application/json", `{}`, []string{matchError}},
		"a number":             {"application/json", `{"match": 1}`, []string{matchError}},
		"an uppercase id":      {"application/json", strings.Replace(linkedBody, "9a8b", "9A8B", 1), []string{matchError}},
		"not an id":            {"application/json", `{"match": "9a8b7c6d"}`, []string{matchError}},
		"an id and a newline":  {"application/json", `{"match": "` + string(linkedMatch) + `\n"}`, []string{matchError}},
		"a speed off the list": {"application/json", withSpeed("3"), []string{speedError}},
		"no speed at all":      {"application/json", withSpeed("0"), []string{speedError}},
		"a negative speed":     {"application/json", withSpeed("-1"), []string{speedError}},
		"half a speed":         {"application/json", withSpeed("1.5"), []string{speedError}},
		"a huge speed":         {"application/json", withSpeed("18446744073709551617"), []string{speedError}},
		"a speed in text":      {"application/json", withSpeed(`"2"`), []string{speedError}},
		"a null speed":         {"application/json", withSpeed("null"), []string{speedError}},
		"both wrong":           {"application/json", `{"speed": 4}`, []string{matchError, speedError}},
		"unknown members":      {"application/json; charset=utf-8", `{"match": "` + string(linkedMatch) + `", "z": 1, "a/b": 2}`, []string{"pointer /a~1b", "pointer /z"}},
		"plain text":           {"text/plain", linkedBody, []string{"parameter Content-Type"}},
		"no content type":      {"", linkedBody, []string{"parameter Content-Type"}},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			world := worldWithLinkedMatch(t)
			request := newRequest(t, http.MethodPost, "/replays", strings.NewReader(tt.body))
			request.Header.Set("Content-Type", tt.contentType)

			assertInvalidRequest(t, send(t, testsupport.NewFakeReadinessCheck(), world, request), "/replays", tt.want...)

			if kept := world.store.Len(); kept != 0 {
				t.Errorf("%d Replays were kept, want none", kept)
			}
		})
	}
}

func TestAReplayThatNeverExistedIsNotFound(t *testing.T) {
	t.Parallel()

	assertProblemAt(t, get(t, newWorld(), firstReplay), http.StatusNotFound, "live.replay-not-found", firstReplay)
}

func TestReadingAReplayWhileTheStoreIsOutIsUnavailable(t *testing.T) {
	t.Parallel()

	world := worldWithLinkedMatch(t)
	post(t, world, linkedBody)
	world.store.Stop()

	assertProblemAt(t, get(t, world, firstReplay), http.StatusServiceUnavailable, "common.dependency-unavailable", firstReplay)
}

func TestAnIDThatIsNotAnUUIDIsAnInvalidRequest(t *testing.T) {
	t.Parallel()

	for _, path := range []string{"/replays/1", "/matches/1/replayability", "/replays/AAAAAAAA-0000-4000-8000-000000000001"} {
		assertInvalidRequest(t, get(t, newWorld(), path), path, "parameter id")
	}
}

func TestReplayabilityTellsWhetherTheMatchHasWhatAReplayReads(t *testing.T) {
	t.Parallel()

	world := worldWithLinkedMatch(t)

	assertJSON(t, get(t, world, replayability), http.StatusOK, "Replayability", map[string]any{"replayable": true})
	assertJSON(t, get(t, world, "/matches/"+string(otherMatch)+"/replayability"), http.StatusOK, "Replayability", map[string]any{"replayable": false})

	world.matches.Stop(t)
	assertProblemAt(t, get(t, world, replayability), http.StatusServiceUnavailable, "common.dependency-unavailable", replayability)
}

func newRequest(t *testing.T, method, target string, body io.Reader) *http.Request {
	t.Helper()

	request := httptest.NewRequestWithContext(t.Context(), method, target, body)
	request.Header.Set("Content-Type", "application/json")

	return request
}

func post(t *testing.T, world *world, body string) exchange {
	t.Helper()

	return send(t, testsupport.NewFakeReadinessCheck(), world, newRequest(t, http.MethodPost, "/replays", strings.NewReader(body)))
}

func get(t *testing.T, world *world, target string) exchange {
	t.Helper()

	return send(t, testsupport.NewFakeReadinessCheck(), world, newRequest(t, http.MethodGet, target, nil))
}

func assertJSON(t *testing.T, got exchange, status int, component string, want map[string]any) {
	t.Helper()

	if got.status != status || got.contentType != "application/json" {
		t.Fatalf("answer = %d %s %s, want %d application/json", got.status, got.contentType, got.body, status)
	}

	schema, err := contract.LoadComponent(liveContractPath, component)
	if err != nil {
		t.Fatal(err)
	}

	var document any
	if err := schema.Decode(got.body, &document); err != nil {
		t.Errorf("the answer is outside the contract: %v", err)
	}

	expected, _ := json.Marshal(want)
	answered, _ := json.Marshal(document)

	if !bytes.Equal(answered, expected) {
		t.Errorf("answer = %s, want %s", answered, expected)
	}
}

func assertInvalidRequest(t *testing.T, got exchange, instance string, want ...string) {
	t.Helper()

	assertProblemAt(t, got, http.StatusBadRequest, "common.invalid-request", instance)

	var problem struct {
		Errors []struct {
			Pointer   *string `json:"pointer"`
			Parameter *string `json:"parameter"`
		} `json:"errors"`
	}
	if err := json.Unmarshal(got.body, &problem); err != nil {
		t.Fatal(err)
	}

	var located []string

	for _, item := range problem.Errors {
		if item.Pointer != nil {
			located = append(located, "pointer "+*item.Pointer)
		}

		if item.Parameter != nil {
			located = append(located, "parameter "+*item.Parameter)
		}
	}

	if strings.Join(located, ", ") != strings.Join(want, ", ") {
		t.Errorf("errors = %q, want %q", located, want)
	}
}
