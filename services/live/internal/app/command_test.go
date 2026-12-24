// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"maps"
	"net/http"
	"net/http/httptest"
	"slices"
	"strings"
	"sync/atomic"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

var errNotAsked = errors.New("the command did not reach the store")

func TestAViewerIsToldWhatEachCommandDoes(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id := stage.create(t, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 10_000}, testsupport.EventTime{Period: 1, Time: 20_000})
		viewer := watch(t, stage.server, id, "")
		viewer.expect(t, "EVENT 1 0-0")
		synctest.Wait()
		stage.clock.Advance(4 * time.Second)

		expectAnswer(t, stage.service, id, "pause", "", http.StatusOK, "PAUSED")
		viewer.expect(t, "STATE PAUSED")

		back := watch(t, stage.server, id, "?after=1")
		back.expect(t, "SNAPSHOT 0-0")

		if state := back.stateOfSnapshot(t); state != domain.ReplayPaused {
			t.Errorf("the snapshot says %s, want still %s", state, domain.ReplayPaused)
		}

		stage.clock.Advance(time.Minute)
		expectAnswer(t, stage.service, id, "resume", "", http.StatusOK, "PLAYING")
		back.expect(t, "STATE PLAYING")
		expectAnswer(t, stage.service, id, "speed", `{"speed": 2}`, http.StatusOK, "PLAYING")

		synctest.Wait()
		stage.clock.Advance(3 * time.Second)
		viewer.expect(t, "EVENT 2 0-0")

		expectAnswer(t, stage.service, id, "end", "", http.StatusOK, "ENDED")
		viewer.expect(t, "STATE ENDED")
		expectAnswer(t, stage.service, id, "resume", "", http.StatusConflict, "live.replay-not-active")
	})
}

func TestEventsPublishedBeforeACommandStillArriveAfterIt(t *testing.T) {
	t.Parallel()

	for command, state := range map[string]domain.ReplayState{"pause": domain.ReplayPaused, "end": domain.ReplayEnded} {
		t.Run(command, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				stage := newStage(t)
				id := stage.create(t, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 1000},
					testsupport.EventTime{Period: 1, Time: 2000}, testsupport.EventTime{Period: 1, Time: 5000})
				viewer := watch(t, stage.server, id, "")
				viewer.expect(t, "EVENT 1 0-0")
				synctest.Wait()

				stage.events.FailWith(domain.DependencyUnavailable(errNotAsked))

				for range 2 {
					stage.clock.Advance(time.Second)
					synctest.Wait()
				}

				stage.events.Start()
				expectAnswer(t, stage.service, id, command, "", http.StatusOK, string(state))
				viewer.expect(t, "STATE "+string(state))

				if received := viewer.received(); slices.Contains(received, "EVENT 2 0-0") || slices.Contains(received, "EVENT 3 0-0") {
					t.Fatalf("received %q, want no event that waits for its retry", received)
				}

				for range 11 {
					stage.clock.Advance(time.Second)
					synctest.Wait()
				}

				viewer.expect(t, "EVENT 2 0-0", "EVENT 3 0-0")

				if published := len(stage.publisher.Publications(id)); published != 3 {
					t.Errorf("%d events published, want 3: none after the command", published)
				}
			})
		})
	}
}

func TestTheEleventhReplayIsRefusedUntilOneEnds(t *testing.T) {
	t.Parallel()

	stage := newStage(t)
	first := stage.create(t, testsupport.EventTime{Period: 1})

	for range 9 {
		expectCreation(t, stage.service, http.StatusCreated)
	}

	expectCreation(t, stage.service, http.StatusTooManyRequests)
	expectAnswer(t, stage.service, first, "end", "", http.StatusOK, "ENDED")
	expectCreation(t, stage.service, http.StatusCreated)
	expectCreation(t, stage.service, http.StatusTooManyRequests)
}

func TestTheLimitIsTheOneTheServiceWasSetUpWith(t *testing.T) {
	t.Parallel()

	for _, most := range []int{1, 2, 12} {
		configured := settings
		configured.MaxActiveReplays = most

		stage := newStageWith(t, configured)
		stage.create(t, testsupport.EventTime{Period: 1})

		for range most - 1 {
			expectCreation(t, stage.service, http.StatusCreated)
		}

		expectCreation(t, stage.service, http.StatusTooManyRequests)
	}
}

func TestTheReplaysInEachStateAreExportedEvenIfTheServiceStopsWithTheStoreOut(t *testing.T) {
	collector := &otlpCollector{}
	receiver := httptest.NewServer(collector)
	t.Cleanup(receiver.Close)
	t.Setenv("OTEL_EXPORTER_OTLP_ENDPOINT", receiver.URL)

	stage := newStage(t)
	playing := stage.create(t, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 60_000})
	ended := stage.create(t, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 60_000})

	expectCreation(t, stage.service, http.StatusCreated)
	expectCreation(t, stage.service, http.StatusCreated)
	expectAnswer(t, stage.service, ended, "end", "", http.StatusOK, "ENDED")
	watch(t, stage.server, playing, "").expect(t, "EVENT 1 0-0")
	stage.awaitState(t, playing, domain.ReplayPlaying)

	stage.replays.Stop()

	refused := make(chan int, 1)

	go func() { refused <- call(t, stage.service, playing, "pause", "").Code }()

	testsupport.Eventually(t, replayTimeout, func(context.Context) error {
		if !strings.Contains(stage.log.String(), "save the progress of the replay") {
			return errNotAsked
		}

		return nil
	})

	started := time.Now()

	if err := stage.service.Shutdown(context.WithoutCancel(t.Context())); err != nil {
		t.Errorf("Shutdown() = %v", err)
	}

	if took := time.Since(started); took > 3*time.Second {
		t.Errorf("Shutdown() took %v, want at most 3s", took)
	}

	if status := <-refused; status != http.StatusServiceUnavailable {
		t.Errorf("the pending command answered %d, want %d", status, http.StatusServiceUnavailable)
	}

	if got, want := collector.currentReplays(t), map[string]int64{"PLAYING": 1, "PAUSED": 2, "COMPLETED": 0, "ENDED": 1}; !maps.Equal(got, want) {
		t.Errorf("exported live.replays.current.count = %v, want %v", got, want)
	}
}

func TestNoCountIsExportedBeforeTheStoreAnswers(t *testing.T) {
	collector := &otlpCollector{}
	receiver := httptest.NewServer(collector)
	t.Cleanup(receiver.Close)
	t.Setenv("OTEL_EXPORTER_OTLP_ENDPOINT", receiver.URL)

	ports := fakePorts(testsupport.NewFakeReadinessCheck())
	replays := testsupport.NewFakeReplayStore(ports.Clock)
	replays.Stop()

	ports.Replays = replays

	svc, err := app.New(t.Context(), io.Discard, ports, settings)
	if err != nil {
		t.Fatalf("app.New: %v", err)
	}

	if err := svc.Shutdown(context.WithoutCancel(t.Context())); err != nil {
		t.Fatalf("shutdown: %v", err)
	}

	if got := collector.currentReplays(t); len(got) > 0 {
		t.Errorf("exported live.replays.current.count = %v, want none: nobody knows it yet", got)
	}
}

func TestACommandAndTheShutdownFitInTheTimeToStopWithAStoreThatHangs(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		const timeToStop = 10 * time.Second

		stage := newStage(t)
		id := stage.create(t, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 60_000})
		watch(t, stage.server, id, "").expect(t, "EVENT 1 0-0")
		stage.awaitState(t, id, domain.ReplayPlaying)
		stage.replays.hung.Store(true)

		started := time.Now()

		expectAnswer(t, stage.service, id, "pause", "", http.StatusServiceUnavailable, "common.dependency-unavailable")

		if err := stage.service.Shutdown(context.WithoutCancel(t.Context())); err != nil {
			t.Errorf("Shutdown() = %v", err)
		}

		if took := time.Since(started); took >= timeToStop {
			t.Errorf("the command and Shutdown() took %v, want less than %v", took, timeToStop)
		}
	})
}

type hangingReplays struct {
	*testsupport.FakeReplayStore

	hung atomic.Bool
}

func (s *hangingReplays) SaveProgress(ctx context.Context, replay domain.Replay) error {
	if s.hung.Load() {
		<-ctx.Done()

		return domain.DependencyUnavailable(ctx.Err())
	}

	return s.FakeReplayStore.SaveProgress(ctx, replay)
}

func (c *otlpCollector) currentReplays(t *testing.T) map[string]int64 {
	t.Helper()

	counts := map[string]int64{}

	for _, metric := range c.metrics(t, "live.replays.current.count") {
		for _, point := range metric.GetGauge().GetDataPoints() {
			counts[point.GetAttributes()[0].GetValue().GetStringValue()] = point.GetAsInt()
		}
	}

	return counts
}

func call(t *testing.T, svc *app.Service, id domain.ReplayID, command, body string) *httptest.ResponseRecorder {
	t.Helper()

	return send(t, svc, "/replays/"+string(id)+"/"+command, body)
}

func send(t *testing.T, svc *app.Service, path, body string) *httptest.ResponseRecorder {
	t.Helper()

	request := httptest.NewRequestWithContext(t.Context(), http.MethodPost, path, strings.NewReader(body))
	request.Header.Set("Content-Type", "application/json")

	response := httptest.NewRecorder()
	svc.Handler.ServeHTTP(response, request)

	return response
}

func expectCreation(t *testing.T, svc *app.Service, want int) {
	t.Helper()

	if response := send(t, svc, "/replays", fmt.Sprintf(`{"match": %q}`, linkedMatch)); response.Code != want {
		t.Errorf("POST /replays = %d %s, want %d", response.Code, response.Body, want)
	}
}

func expectAnswer(t *testing.T, svc *app.Service, id domain.ReplayID, command, body string, status int, want string) {
	t.Helper()

	response := call(t, svc, id, command, body)

	var answer struct{ State, Code string }
	if err := json.Unmarshal(response.Body.Bytes(), &answer); err != nil || response.Code != status || answer.State+answer.Code != want {
		t.Errorf("%s = %d %s, want %d with %s", command, response.Code, response.Body, status, want)
	}
}
