// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package matchsource_test

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/matchsource"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	contractsDir = "../../../../../contracts"

	match  domain.MatchID  = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d"
	replay domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"

	eventsRecord     = "2f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b"
	threeSixtyRecord = "3a9d2b5f-7c4e-5f80-8b2c-4d6e8f0a2b3c"

	referencesPath = "/catalog/matches/" + string(match) + "/references/statsbomb"
	eventsPage     = "/ingestion/raw-records?kind=events&match=9000001"
	threeSixtyPage = "/ingestion/raw-records?kind=three-sixty&match=9000001"
	eventsContent  = "/ingestion/raw-records/" + eventsRecord + "/versions/2/content"
	framesContent  = "/ingestion/raw-records/" + threeSixtyRecord + "/versions/1/content"

	emptyPage = `{"items": [], "offset": 0, "limit": 50, "total": 0}`
)

type reply struct {
	status int
	body   string
	header http.Header
}

func ok(body string) reply { return reply{status: http.StatusOK, body: body} }

func notFound(code string) reply {
	return reply{status: http.StatusNotFound, body: `{"type": "https://example.com/p", "title": "T", "status": 404, "detail": "D", "code": "` + code + `",
		"traceId": "4bf92f3577b34da6a3ce929d0e0e4736", "instance": "/x"}`}
}

func page(record, kind string, version int, validation string) string {
	return fmt.Sprintf(`{"items": [{"id": %q, "source": "statsbomb", "kind": %q, "match": 9000001, "latest": {"version": %d,
		"commit": "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb", "sha256": %q, "size": 10, "validation": %s}}],
		"offset": 0, "limit": 50, "total": 1}`, record, kind, version, strings.Repeat("a", 64), validation)
}

func references(home, away string) string {
	return fmt.Sprintf(`{"dataProvider": "statsbomb", "match": {"id": %q, "externalId": "9000001"},
		"homeTeam": {"id": "3c4d5e6f-7081-4293-a4b5-c6d7e8f90a1b", "externalId": %q},
		"awayTeam": {"id": "4d5e6f70-8192-43a4-b5c6-d7e8f90a1b2c", "externalId": %q},
		"players": [{"id": "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d", "externalId": "920000010"}]}`, match, home, away)
}

func shootout() map[string]reply {
	synthetic := testsupport.ShootoutMatch()

	return map[string]reply{
		referencesPath: ok(references(synthetic.HomeTeam, synthetic.AwayTeam)),
		eventsPage:     ok(page(eventsRecord, "events", 2, `{"passed": true}`)),
		threeSixtyPage: ok(page(threeSixtyRecord, "three-sixty", 1, `{"passed": true}`)),
		eventsContent:  ok(string(synthetic.Events)),
		framesContent:  ok(string(synthetic.ThreeSixty)),
	}
}

func TestReadsTheLatestVersionsAndTranslatesThem(t *testing.T) {
	t.Parallel()

	source := sourceOver(t, shootout())

	reading, err := source.LatestReading(t.Context(), match)
	if err != nil {
		t.Fatal(err)
	}

	if reading.Versions.Events != (domain.RawRecordVersion{RawRecord: eventsRecord, Version: 2}) ||
		reading.Versions.FreezeFrames == nil || *reading.Versions.FreezeFrames != (domain.RawRecordVersion{RawRecord: threeSixtyRecord, Version: 1}) {
		t.Errorf("LatestReading() = %+v, want version 2 of the events and 1 of the freeze frames", reading)
	}

	events, err := source.MatchEvents(t.Context(), replay, reading)
	if err != nil {
		t.Fatal(err)
	}

	teams, frames, known := map[domain.Side]bool{}, 0, 0
	for _, event := range events {
		teams[event.Team] = true

		if event.FreezeFrame != nil {
			frames++
		}

		if event.Player != nil && event.Player.ID == "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d" {
			known++
		}
	}

	if len(events) != 78 || len(teams) != 2 || frames != 6 || known == 0 {
		t.Errorf("MatchEvents() gave %d events of the sides %v, %d with a freeze frame and %d of the known Player, want 78, both, 6 and some",
			len(events), teams, frames, known)
	}
}

func TestEachAnswerThatIsNotTheMatchHasItsProblem(t *testing.T) {
	t.Parallel()

	invalid := `{"passed": false, "error": "/0/index: missing"}`

	cases := map[string]struct {
		path  string
		reply reply
		want  domain.ProblemCode
	}{
		"no such Match":                    {referencesPath, notFound("catalog.match-not-found"), domain.MatchNotReplayableCode},
		"no Match Link":                    {referencesPath, notFound("catalog.match-link-not-found"), domain.MatchNotReplayableCode},
		"no such route in the catalog":     {referencesPath, notFound("common.not-found"), domain.DependencyUnavailableCode},
		"a 404 that is not a Problem":      {referencesPath, reply{status: 404, body: "<html>"}, domain.DependencyUnavailableCode},
		"a catalog that fails":             {referencesPath, reply{status: 500}, domain.DependencyUnavailableCode},
		"references outside the contract":  {referencesPath, ok(`{"dataProvider": "statsbomb"}`), domain.DependencyUnavailableCode},
		"references of other Teams":        {referencesPath, ok(references("1", "2")), domain.MatchNotReplayableCode},
		"no events":                        {eventsPage, ok(emptyPage), domain.MatchNotReplayableCode},
		"events outside their schema":      {eventsPage, ok(page(eventsRecord, "events", 2, invalid)), domain.MatchNotReplayableCode},
		"an ingestion that fails":          {eventsPage, reply{status: 503}, domain.DependencyUnavailableCode},
		"a page outside the contract":      {eventsPage, ok(`{"items": []}`), domain.DependencyUnavailableCode},
		"a version that fits no int64":     {eventsPage, ok(strings.Replace(page(eventsRecord, "events", 2, `{"passed": true}`), `"version": 2`, `"version": 9223372036854775808`, 1)), domain.DependencyUnavailableCode},
		"freeze frames outside the schema": {threeSixtyPage, ok(page(threeSixtyRecord, "three-sixty", 1, invalid)), domain.MatchNotReplayableCode},
		"freeze frames that fail":          {threeSixtyPage, reply{status: 500}, domain.DependencyUnavailableCode},
		"content that is gone":             {eventsContent, notFound("ingestion.raw-record-not-found"), domain.DependencyUnavailableCode},
		"content of the frames that fails": {framesContent, reply{status: 503}, domain.DependencyUnavailableCode},
		"content cut short":                {eventsContent, reply{status: 200, body: "[", header: http.Header{"Content-Length": {"100"}}}, domain.DependencyUnavailableCode},
		"content that does not decompress": {eventsContent, reply{status: 200, body: "plain", header: http.Header{"Content-Encoding": {"gzip"}}}, domain.DependencyUnavailableCode},
		"content that is not JSON":         {eventsContent, ok("not json"), domain.MatchNotReplayableCode},
	}
	for name, tt := range cases {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			replies := shootout()
			replies[tt.path] = tt.reply
			source := sourceOver(t, replies)

			reading, err := source.LatestReading(t.Context(), match)
			if err == nil {
				_, err = source.MatchEvents(t.Context(), replay, reading)
			}

			var got *domain.DomainError
			if !errors.As(err, &got) || got.Code() != tt.want {
				t.Fatalf("error = %v, want code %s", err, tt.want)
			}

			if tt.want == domain.DependencyUnavailableCode && errors.Unwrap(got) == nil {
				t.Error("the error has no cause for the logs")
			}
		})
	}
}

func TestReadingFailsOnceTheContextIsDone(t *testing.T) {
	t.Parallel()

	source := sourceOver(t, shootout())
	ctx, cancel := context.WithCancel(t.Context())
	cancel()

	if _, err := source.LatestReading(ctx, match); !errors.Is(err, context.Canceled) {
		t.Errorf("LatestReading(canceled) = %v, want it caused by %v", err, context.Canceled)
	}

	if _, err := source.MatchEvents(ctx, replay, domain.MatchReading{}); !errors.Is(err, context.Canceled) {
		t.Errorf("MatchEvents(canceled) = %v, want it caused by %v", err, context.Canceled)
	}
}

func TestNewRefusesABaseURLOrContractsItCannotUse(t *testing.T) {
	t.Parallel()

	const good = "http://catalog:8081"

	for name, arguments := range map[string][3]string{
		"a relative catalog URL": {"catalog:8081", good, contractsDir},
		"a broken ingestion URL": {good, "http://[", contractsDir},
		"another scheme":         {good, "ftp://ingestion", contractsDir},
		"no contracts":           {good, good, t.TempDir()},
	} {
		if source, err := matchsource.New(arguments[0], arguments[1], arguments[2]); err == nil {
			t.Errorf("%s gave %v, want an error", name, source)
		}
	}
}

func sourceOver(t *testing.T, replies map[string]reply) *matchsource.Source {
	t.Helper()

	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		answer, known := replies[r.URL.RequestURI()]
		if !known {
			answer = reply{status: http.StatusTeapot}
		}

		for name, values := range answer.header {
			w.Header()[name] = values
		}

		w.WriteHeader(answer.status)
		_, _ = io.WriteString(w, answer.body)
	}))
	t.Cleanup(server.Close)

	source, err := matchsource.New(server.URL+"/catalog", server.URL+"/ingestion/", contractsDir)
	if err != nil {
		t.Fatal(err)
	}

	return source
}
