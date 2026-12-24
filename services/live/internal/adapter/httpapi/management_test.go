// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi_test

import (
	"context"
	"encoding/json"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	reprocessingPath = "/dead-letters/reprocessing"
	managementHost   = "127.0.0.1:8081"

	keptReplay domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"
	goneReplay domain.ReplayID = "8c2d3e4f-5061-4728-93a4-b5c6d7e8f90a"
)

type failingQueue struct {
	*testsupport.FakeDeadLetterQueue

	during func()
}

func (q *failingQueue) Read(ctx context.Context, each func(ctx context.Context, failed domain.FailedMatchEvent) error) error {
	return q.FakeDeadLetterQueue.Read(ctx, func(ctx context.Context, failed domain.FailedMatchEvent) error {
		err := each(ctx, failed)

		if during := q.during; during != nil {
			q.during = nil

			during()
		}

		return err
	})
}

type management struct {
	queue       *failingQueue
	publisher   *testsupport.FakeMatchEventPublisher
	deadLetters *domain.DeadLetters
}

func newManagement(t *testing.T) *management {
	t.Helper()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	queue, publisher := &failingQueue{FakeDeadLetterQueue: testsupport.NewFakeDeadLetterQueue()}, testsupport.NewFakeMatchEventPublisher(clock)
	replays, events := testsupport.NewFakeReplayStore(clock), testsupport.NewFakeMatchEventStore(clock)
	expiresAt := clock.Now().Add(time.Hour)

	if err := replays.Create(t.Context(), domain.Replay{ID: keptReplay, ExpiresAt: expiresAt}); err != nil {
		t.Fatal(err)
	}

	if _, err := events.Store(t.Context(), domain.MatchEvent{Replay: keptReplay, Index: 1}, expiresAt); err != nil {
		t.Fatal(err)
	}

	for _, message := range []domain.MatchEventMessage{
		{Key: string(keptReplay), Index: "1"},
		{Key: string(keptReplay), Index: "2"},
		{Key: string(keptReplay), Index: "3"},
		{Key: string(keptReplay), Index: "4"},
		{Key: string(goneReplay), Index: "1"},
		{Key: string(goneReplay), Index: "2"},
		{Key: string(keptReplay)},
		{},
		{Index: "1"},
		{Key: "\xff"},
	} {
		if err := queue.Send(t.Context(), domain.FailedMatchEvent{Message: message}); err != nil {
			t.Fatal(err)
		}
	}

	return &management{queue: queue, publisher: publisher, deadLetters: domain.NewDeadLetters(queue, publisher, replays, events, clock)}
}

func (m *management) send(t *testing.T, request *http.Request) exchange {
	t.Helper()

	return exchangeWith(t, request, func(logger *slog.Logger) http.Handler { return httpapi.NewManagementHandler(m.deadLetters, logger) })
}

func command(t *testing.T, target string) *http.Request {
	t.Helper()

	request := httptest.NewRequestWithContext(t.Context(), http.MethodPost, target, nil)
	request.Host = managementHost

	return request
}

func counted(republished, alreadyStored, expired, unreadable int) map[string]any {
	return map[string]any{"republished": republished, "alreadyStored": alreadyStored, "expired": expired, "unreadable": unreadable}
}

func TestTheReprocessingAnswersAndLogsWhatBecameOfTheDeadLetters(t *testing.T) {
	t.Parallel()

	for target, want := range map[string]map[string]any{
		reprocessingPath: counted(3, 1, 2, 4),
		reprocessingPath + "?replay=" + string(keptReplay):  counted(3, 1, 0, 1),
		reprocessingPath + "?replay=" + string(goneReplay):  counted(0, 0, 2, 0),
		reprocessingPath + "?replay=" + string(linkedMatch): counted(0, 0, 0, 0),
	} {
		t.Run(target, func(t *testing.T) {
			t.Parallel()

			got := newManagement(t).send(t, command(t, target))
			assertJSON(t, got, http.StatusOK, "Reprocessing", want)

			line := assertLogLine(t, got, "INFO", "dead letters reprocessed")
			for logged, answered := range map[string]string{
				"republished": "republished", "already_stored": "alreadyStored", "expired": "expired", "unreadable": "unreadable",
			} {
				if count := want[answered].(int); line[logged] != float64(count) {
					t.Errorf("%s in the log = %v, want %d", logged, line[logged], count)
				}
			}

			assertNoReplayID(t, got)
		})
	}
}

func TestAReprocessingThatStopsMidwayTellsWhatItDid(t *testing.T) {
	t.Parallel()

	world := newManagement(t)
	world.queue.during = world.publisher.Stop

	got := world.send(t, command(t, reprocessingPath))
	assertProblemAt(t, got, http.StatusServiceUnavailable, "common.dependency-unavailable", reprocessingPath)

	if detail, _ := got.problem["detail"].(string); !strings.Contains(detail, "0 republished, 1 already stored, 0 expired and 0 unreadable") {
		t.Errorf("detail = %q, want the counts so far", detail)
	}

	assertHidden(t, got, "the dependency is out")

	line := assertLogLine(t, got, "WARN", "stopped midway")
	if line["already_stored"] != 1.0 || line["republished"] != 0.0 || line["error"] != "the dependency is out" {
		t.Errorf("log = %v, want the counts and the cause", line)
	}

	assertNoReplayID(t, got)
}

func TestASecondReprocessingIsRefusedWhileOneRuns(t *testing.T) {
	t.Parallel()

	world := newManagement(t)
	world.queue.during = func() {
		got := world.send(t, command(t, reprocessingPath))
		assertProblemAt(t, got, http.StatusConflict, "live.reprocessing-in-progress", reprocessingPath)

		for _, line := range got.logLines {
			if _, tells := line["republished"]; tells {
				t.Errorf("log = %v, want no counts of a reprocessing that did not start", line)
			}
		}
	}

	assertJSON(t, world.send(t, command(t, reprocessingPath)), http.StatusOK, "Reprocessing", counted(3, 1, 2, 4))
}

func TestAReplayThatIsNotOneLowercaseUUIDReprocessesNothing(t *testing.T) {
	t.Parallel()

	for _, query := range []string{
		"replay=", "replay", "replay=all", "replay=" + strings.ToUpper(string(keptReplay)), "replay=" + string(keptReplay) + "&replay=" + string(keptReplay),
		"replay=" + string(keptReplay) + "&replay=",
		"replay=" + string(keptReplay) + "%", "replay=" + string(keptReplay) + ";", "replay=%zz", "replay=" + string(keptReplay) + "&replay=%zz",
	} {
		world := newManagement(t)
		assertInvalidRequest(t, world.send(t, command(t, reprocessingPath+"?"+query)), reprocessingPath, "parameter replay")

		if republished := world.publisher.Messages(); len(republished) > 0 {
			t.Errorf("?%s republished %d messages, want none", query, len(republished))
		}
	}
}

func TestAParameterTheReprocessingDoesNotHaveReprocessesNothing(t *testing.T) {
	t.Parallel()

	for query, name := range map[string]string{
		"replays=" + string(keptReplay): "replays", "Replay=" + string(keptReplay): "Replay", "replay=" + string(keptReplay) + "&other=": "other",
		"=" + string(keptReplay): "=", "replay;": "replay;", "%replay=" + string(keptReplay): "%replay", "a;replay=" + string(keptReplay): "a;replay",
	} {
		world := newManagement(t)
		assertInvalidRequest(t, world.send(t, command(t, reprocessingPath+"?"+query)), reprocessingPath, "parameter "+name)

		if republished := world.publisher.Messages(); len(republished) > 0 {
			t.Errorf("?%s republished %d messages, want none", query, len(republished))
		}
	}
}

func TestTheManagementAnswersOnlyItsLocalHostsAndNoBrowser(t *testing.T) {
	t.Parallel()

	for host, known := range map[string]bool{
		"localhost:8081": true, "127.0.0.1:8081": true, "live:8081": false, "localhost:8080": false, knownHost: false, "evil.example": false, "": false,
	} {
		request := command(t, reprocessingPath)
		request.Host = host

		got := newManagement(t).send(t, request)
		if known {
			assertJSON(t, got, http.StatusOK, "Reprocessing", counted(3, 1, 2, 4))
		} else {
			assertInvalidRequest(t, got, reprocessingPath, "parameter Host")
		}
	}

	for _, origins := range [][]string{{webOrigin}, {"http://127.0.0.1:8081"}, {"null"}, {""}, {"", ""}} {
		for _, method := range []string{http.MethodPost, http.MethodOptions} {
			request := command(t, reprocessingPath)
			request.Method = method
			request.Header = http.Header{"Origin": origins, "Access-Control-Request-Method": {http.MethodPost}}

			world := newManagement(t)
			got := world.send(t, request)
			assertInvalidRequest(t, got, reprocessingPath, "parameter Origin")

			if allowed := got.header.Get("Access-Control-Allow-Origin"); allowed != "" || len(world.publisher.Messages()) > 0 {
				t.Errorf("%s from %q allows %q and republished %d messages, want none", method, origins, allowed, len(world.publisher.Messages()))
			}
		}
	}
}

func TestTheManagementHasOnlyTheReprocessing(t *testing.T) {
	t.Parallel()

	for _, path := range []string{"/", "/replays", firstReplay, replayability, "/livez", "/readyz", reprocessingPath + "/"} {
		assertProblemAt(t, newManagement(t).send(t, command(t, path)), http.StatusNotFound, "common.not-found", path)
	}

	request := command(t, reprocessingPath)
	request.Method = http.MethodGet

	got := newManagement(t).send(t, request)
	assertProblemAt(t, got, http.StatusMethodNotAllowed, "common.method-not-allowed", reprocessingPath)

	if got.allow != http.MethodPost {
		t.Errorf("Allow = %q, want %q", got.allow, http.MethodPost)
	}
}

func TestThePublicAPIHasNoReprocessing(t *testing.T) {
	t.Parallel()

	assertProblemAt(t, serve(t, http.MethodPost, reprocessingPath), http.StatusNotFound, "common.not-found", reprocessingPath)
}

func assertNoReplayID(t *testing.T, got exchange) {
	t.Helper()

	logged, err := json.Marshal(got.logLines)
	if err != nil {
		t.Fatal(err)
	}

	for _, id := range []domain.ReplayID{keptReplay, goneReplay} {
		if strings.Contains(string(logged)+string(got.body), string(id)) {
			t.Errorf("the id of a Replay is in the answer %s or in the log %s", got.body, logged)
		}
	}
}
