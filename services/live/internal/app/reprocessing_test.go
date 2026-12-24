// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const allRetries = 2 * time.Minute

func TestTheEventsOfTheDeadLettersComeBackByCommandAndTheScoreboardIsRight(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.keep(t)
		stage.publish(t, quiet(1), goal(2, 1, domain.SideHome))

		stage.events.Stop()
		stage.publish(t, goal(3, 1, domain.SideAway), goal(4, 1, domain.SideHome))
		stage.awaitDeadLetters(t, 2)
		stage.events.Start()

		stage.expectStored(t, 2)
		stage.expectScoreboard(t, 4, 1, 0)

		viewer := watch(t, stage.server, keptReplay, "?after=2")
		viewer.expect(t, "SNAPSHOT 1-0")

		stage.expectReprocessing(t, "", `{"republished":2,"alreadyStored":0,"expired":0,"unreadable":0}`)
		viewer.expect(t, "EVENT 3 1-1", "EVENT 4 2-1")
		stage.expectStored(t, 4)
		stage.expectScoreboard(t, 4, 2, 1)

		for _, query := range []string{"", "?replay=" + string(keptReplay)} {
			stage.expectReprocessing(t, query, `{"republished":0,"alreadyStored":2,"expired":0,"unreadable":0}`)
		}

		synctest.Wait()
		stage.expectStored(t, 4)
		stage.expectScoreboard(t, 4, 2, 1)

		if logged := stage.log.String(); strings.Contains(logged, string(keptReplay)) || !strings.Contains(logged, `"republished":2`) {
			t.Errorf("the log tells the id of the Replay, or not the counts:\n%s", logged)
		}
	})
}

func TestACommandCountsTheExpiredAndTheUnreadableOnes(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.keep(t)

		malformed := []domain.MatchEventMessage{{Key: string(keptReplay), Value: []byte("{")}, {Key: string(keptReplay), Index: "7", Value: []byte("{")}}
		for _, message := range malformed {
			if err := stage.publisher.Republish(t.Context(), message); err != nil {
				t.Fatal(err)
			}
		}

		stage.awaitDeadLetters(t, 2)
		stage.expectReprocessing(t, "", `{"republished":1,"alreadyStored":0,"expired":0,"unreadable":1}`)
		stage.awaitDeadLetters(t, 3)

		stage.clock.Advance(24 * time.Hour)
		stage.expectReprocessing(t, "", `{"republished":0,"alreadyStored":0,"expired":1,"unreadable":1}`)
	})
}

func TestCommandsCrossedWithTheConsumptionAndTheRetriesLoseAndRepeatNoEvent(t *testing.T) {
	t.Parallel()

	const total, commanders = 40, 3

	random := testsupport.Rand(t)
	stage := newStage(t)
	stage.keep(t)

	var (
		commanding sync.WaitGroup
		home, away int
	)

	finished, finish := context.WithCancel(t.Context())
	defer finish()

	for range commanders {
		commanding.Go(func() {
			for finished.Err() == nil {
				if status, body := reprocess(t, stage.service, ""); status != http.StatusOK && status != http.StatusConflict && status != http.StatusServiceUnavailable {
					t.Errorf("POST %s = %d %s", "/dead-letters/reprocessing", status, body)
				}
			}
		})
	}

	for index := 1; index <= total; index++ {
		switch random.IntN(4) {
		case 0:
			stage.events.Stop()
			stage.clock.Advance(allRetries)
		case 1:
			stage.events.Start()
			stage.clock.Advance(time.Duration(random.IntN(20)) * time.Second)
		}

		side := domain.SideHome
		if random.IntN(2) == 0 {
			side = domain.SideAway
			away++
		} else {
			home++
		}

		if err := stage.publisher.Publish(t.Context(), goal(index, 1, side)); err != nil {
			t.Fatal(err)
		}
	}

	stage.events.Start()
	testsupport.Eventually(t, replayTimeout, func(context.Context) error {
		stage.clock.Advance(time.Second)

		if stored := stage.stored(t); stored != total {
			return fmt.Errorf("%d events are stored, want %d", stored, total)
		}

		return nil
	})

	finish()
	commanding.Wait()

	stage.expectScoreboard(t, total, home, away)

	status, body := reprocess(t, stage.service, "")

	var done struct{ Republished, Expired, Unreadable int }
	if err := json.Unmarshal([]byte(body), &done); err != nil || status != http.StatusOK || done.Republished+done.Expired+done.Unreadable > 0 {
		t.Errorf("the last command = %d %s, want everything already stored", status, body)
	}
}

func TestACanceledCommandLetsTheNextOneRun(t *testing.T) {
	t.Parallel()

	stage := newStage(t)

	ctx, cancel := context.WithCancel(t.Context())
	cancel()

	if response := reprocessWith(ctx, stage.service, ""); response.Code != http.StatusServiceUnavailable {
		t.Errorf("a canceled command = %d %s, want %d", response.Code, response.Body, http.StatusServiceUnavailable)
	}

	stage.expectReprocessing(t, "", `{"republished":0,"alreadyStored":0,"expired":0,"unreadable":0}`)
}

func TestThePublicAndTheManagementRoutesStayApart(t *testing.T) {
	t.Parallel()

	stage := newStage(t)
	stage.keep(t)

	response := httptest.NewRecorder()
	stage.service.Handler.ServeHTTP(response, httptest.NewRequestWithContext(t.Context(), http.MethodPost, "/dead-letters/reprocessing", nil))

	if response.Code != http.StatusNotFound {
		t.Errorf("the command on the public port = %d %s, want %d", response.Code, response.Body, http.StatusNotFound)
	}

	request := httptest.NewRequestWithContext(t.Context(), http.MethodGet, "/replays/"+string(keptReplay), nil)
	request.Host = "127.0.0.1:8081"
	response = httptest.NewRecorder()
	stage.service.Management.ServeHTTP(response, request)

	if response.Code != http.StatusNotFound || !strings.Contains(response.Body.String(), "common.not-found") {
		t.Errorf("a Replay on the management port = %d %s, want no such route", response.Code, response.Body)
	}
}

func reprocessWith(ctx context.Context, svc *app.Service, query string) *httptest.ResponseRecorder {
	request := httptest.NewRequestWithContext(ctx, http.MethodPost, "/dead-letters/reprocessing"+query, nil)
	request.Host = "127.0.0.1:8081"

	response := httptest.NewRecorder()
	svc.Management.ServeHTTP(response, request)

	return response
}

func reprocess(t *testing.T, svc *app.Service, query string) (int, string) {
	t.Helper()

	response := reprocessWith(t.Context(), svc, query)

	return response.Code, response.Body.String()
}

func (s *stage) expectReprocessing(t *testing.T, query, want string) {
	t.Helper()

	if status, body := reprocess(t, s.service, query); status != http.StatusOK || body != want {
		t.Errorf("POST /dead-letters/reprocessing%s = %d %s, want %d %s", query, status, body, http.StatusOK, want)
	}
}

func (s *stage) awaitDeadLetters(t *testing.T, count int) {
	t.Helper()

	testsupport.Eventually(t, replayTimeout, func(context.Context) error {
		s.clock.Advance(time.Minute)

		if sent := len(s.deadLetters.Sent()); sent != count {
			return fmt.Errorf("%d messages are in the dead letters, want %d", sent, count)
		}

		return nil
	})
}

func (s *stage) stored(t *testing.T) int {
	t.Helper()

	response := httptest.NewRecorder()
	s.service.Handler.ServeHTTP(response, httptest.NewRequestWithContext(t.Context(), http.MethodGet, "/replays/"+string(keptReplay)+"/events", nil))

	var page struct{ Items []json.RawMessage }
	if err := json.Unmarshal(response.Body.Bytes(), &page); err != nil || response.Code != http.StatusOK {
		t.Fatalf("GET /events = %d %s", response.Code, response.Body)
	}

	return len(page.Items)
}

func (s *stage) expectStored(t *testing.T, want int) {
	t.Helper()

	if got := s.stored(t); got != want {
		t.Errorf("%d events are stored, want %d", got, want)
	}
}

func (s *stage) expectScoreboard(t *testing.T, index, home, away int) {
	t.Helper()

	response := httptest.NewRecorder()
	s.service.Handler.ServeHTTP(response, httptest.NewRequestWithContext(t.Context(), http.MethodGet, fmt.Sprintf("/replays/%s/scoreboard?index=%d", keptReplay, index), nil))

	if want := fmt.Sprintf(`{"index":%d,"home":%d,"away":%d}`, index, home, away); response.Code != http.StatusOK || response.Body.String() != want {
		t.Errorf("the Scoreboard = %d %s, want %s", response.Code, response.Body, want)
	}
}
