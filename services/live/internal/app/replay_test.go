// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/coder/websocket"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	linkedMatch   domain.MatchID = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d"
	replayTimeout                = 10 * time.Second
)

func TestAReplayPublishesOnceItIsWatchedAndCompletesAcrossARestart(t *testing.T) {
	t.Parallel()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	matches, publisher := testsupport.NewFakeMatchSource(), testsupport.NewFakeMatchEventPublisher(clock)
	retries := testsupport.NewFakeRetryQueue()
	ports := app.Ports{
		Readiness:    testsupport.NewFakeReadinessCheck(),
		Matches:      matches,
		Replays:      testsupport.NewFakeReplayStore(clock),
		Events:       testsupport.NewFakeMatchEventStore(clock),
		Publisher:    publisher,
		Subscription: testsupport.NewFakeMatchEventSubscription(publisher, retries),
		Retries:      retries,
		DeadLetters:  testsupport.NewFakeDeadLetterQueue(),
		Clock:        clock,
		IDs:          &testsupport.FakeReplayIDGenerator{},
	}

	matches.Link(t, linkedMatch, "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d")
	matches.IngestEventsAt(t, linkedMatch, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 60_000})

	first := start(t, ports)
	created := request(t, first, http.MethodPost, "/replays", fmt.Sprintf(`{"match": %q, "speed": 30}`, linkedMatch))
	awaitReplay(t, first, publisher, created.ID, "PAUSED", 0)

	watched := watch(t, serveOnPipe(t, first), created.ID, "")
	awaitReplay(t, first, publisher, created.ID, "PLAYING", 1)

	if err := first.Shutdown(context.WithoutCancel(t.Context())); err != nil {
		t.Fatalf("shutdown: %v", err)
	}

	watched.expectClosed(t, websocket.StatusGoingAway)

	second := start(t, ports)
	t.Cleanup(func() { _ = second.Shutdown(context.WithoutCancel(t.Context())) })

	watch(t, serveOnPipe(t, second), created.ID, "?after=1")
	testsupport.Eventually(t, replayTimeout, func(context.Context) error {
		clock.Advance(time.Second)

		return replayIs(t, second, publisher, created.ID, "COMPLETED", 2)
	})

	testsupport.Eventually(t, replayTimeout, func(context.Context) error {
		response := httptest.NewRecorder()
		second.Handler.ServeHTTP(response, httptest.NewRequestWithContext(t.Context(), http.MethodGet, "/replays/"+string(created.ID)+"/events", nil))

		if stored := strings.Count(response.Body.String(), `"index"`); response.Code != http.StatusOK || stored != 2 {
			return fmt.Errorf("the Replay has %d events stored, want 2: %d %s", stored, response.Code, response.Body)
		}

		return nil
	})
}

func TestACreationAnsweredUnavailableIsDiscardedOnceTheStoreAnswers(t *testing.T) {
	t.Parallel()

	ports := fakePorts(testsupport.NewFakeReadinessCheck())
	clock := testsupport.NewFakeClock(ports.Clock.Now())
	matches, store := testsupport.NewFakeMatchSource(), testsupport.NewFakeReplayStore(clock)
	ports.Matches, ports.Replays, ports.Clock = matches, store, clock

	matches.Link(t, linkedMatch, "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d")
	matches.IngestEvents(t, linkedMatch, 1)

	svc := start(t, ports)
	t.Cleanup(func() { _ = svc.Shutdown(context.WithoutCancel(t.Context())) })

	request(t, svc, http.MethodPost, "/replays", fmt.Sprintf(`{"match": %q}`, linkedMatch))
	store.LoseAnswers()

	creation := httptest.NewRequestWithContext(t.Context(), http.MethodPost, "/replays", strings.NewReader(fmt.Sprintf(`{"match": %q}`, linkedMatch)))
	creation.Header.Set("Content-Type", "application/json")

	response := httptest.NewRecorder()
	svc.Handler.ServeHTTP(response, creation)

	if kept := store.Len(); response.Code != http.StatusServiceUnavailable || kept != 2 {
		t.Fatalf("POST /replays = %d with %d Replays kept, want %d with 2", response.Code, kept, http.StatusServiceUnavailable)
	}

	store.Start()
	testsupport.Eventually(t, replayTimeout, func(context.Context) error {
		clock.Advance(time.Second)

		if kept := store.Len(); kept != 1 {
			return fmt.Errorf("%d Replays are kept, want only the one created", kept)
		}

		return nil
	})
}

type replayAnswer struct {
	ID    domain.ReplayID `json:"id"`
	State string          `json:"state"`
}

func start(t *testing.T, ports app.Ports) *app.Service {
	t.Helper()

	svc, err := app.New(t.Context(), io.Discard, ports, settings)
	if err != nil {
		t.Fatalf("app.New: %v", err)
	}

	return svc
}

func request(t *testing.T, svc *app.Service, method, path, body string) replayAnswer {
	t.Helper()

	request := httptest.NewRequestWithContext(t.Context(), method, path, strings.NewReader(body))
	request.Header.Set("Content-Type", "application/json")

	response := httptest.NewRecorder()
	svc.Handler.ServeHTTP(response, request)

	var answer replayAnswer
	if err := json.Unmarshal(response.Body.Bytes(), &answer); err != nil || answer.ID == "" {
		t.Fatalf("%s %s = %d %s", method, path, response.Code, response.Body)
	}

	return answer
}

func awaitReplay(t *testing.T, svc *app.Service, publisher *testsupport.FakeMatchEventPublisher, id domain.ReplayID, state string, published int) {
	t.Helper()

	testsupport.Eventually(t, replayTimeout, func(context.Context) error { return replayIs(t, svc, publisher, id, state, published) })
}

func replayIs(t *testing.T, svc *app.Service, publisher *testsupport.FakeMatchEventPublisher, id domain.ReplayID, state string, published int) error {
	t.Helper()

	got := request(t, svc, http.MethodGet, "/replays/"+string(id), "")
	if count := len(publisher.Publications(id)); got.State != state || count != published {
		return fmt.Errorf("the Replay is %s with %d events published, want %s with %d", got.State, count, state, published)
	}

	return nil
}
