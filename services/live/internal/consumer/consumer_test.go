// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package consumer_test

import (
	"bytes"
	"context"
	"encoding/json/v2"
	"errors"
	"log/slog"
	"maps"
	"math"
	"reflect"
	"slices"
	"strconv"
	"strings"
	"sync"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/consumer"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	replay domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"
	other  domain.ReplayID = "8c2d3e4f-5061-4728-93a4-b5c6d7e8f90a"
)

const (
	stored   = string(consumer.Stored)
	repeated = string(consumer.Repeated)
	expired  = string(consumer.Expired)
)

var (
	startOfTheTest = time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC)
	errUnexpected  = errors.New("nobody expects this")
)

type counts map[string]int

func retried(stage domain.DeliveryStage) string { return "to " + stage.String() }

func dead(cause domain.FailureCause) string { return "dead of " + string(cause) }

func TestStoresEachEventOnceAndCountsTheRepetitions(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		world.start()
		world.publish(t, replay, 1, 2, 1, 3, 2)
		world.publish(t, other, 1)

		world.assertStored(t, replay, 1, 2, 3)
		world.assertStored(t, other, 1)
		world.assertSettled(t, counts{stored: 4, repeated: 2})
		world.assertNotified(t, world.publisher.Publications(replay), world.publisher.Publications(other))
		world.shutdown(t)
	})
}

func TestDropsTheEventsOfAReplayThatExpiredOrThatNobodyKeeps(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		world.start()
		world.clock.Advance(time.Hour)
		world.publish(t, replay, 1)
		world.publish(t, "9d3e4f50-6172-4839-84b5-c6d7e8f90a1b", 1)

		world.assertStored(t, replay)
		world.assertSettled(t, counts{expired: 2})
		world.assertNotified(t)
		world.shutdown(t)
	})
}

func TestTheEventsExpireWithTheirReplay(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		world.start()
		world.clock.Advance(59 * time.Minute)
		world.publish(t, replay, 1)
		world.assertStored(t, replay, 1)

		world.clock.Advance(time.Minute)
		world.assertStored(t, replay)
		world.shutdown(t)
	})
}

func TestAnEventIsNotifiedOnceItIsStoredAndBeforeItIsSettled(t *testing.T) {
	t.Parallel()

	for _, stage := range []domain.DeliveryStage{domain.FirstDelivery, domain.FirstRetry} {
		t.Run(stage.String(), func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t)
				world.onNotify = func(published domain.Publication) {
					stored, err := world.events.Contains(t.Context(), published.Event.Replay, published.Event.Index)
					if unsettled := world.subscription.Unsettled(stage); err != nil || !stored || unsettled != 1 {
						t.Errorf("notified with the event stored = %v, %v, and %d unsettled, want it stored and unsettled", stored, err, unsettled)
					}
				}
				world.start()

				if stage == domain.FirstRetry {
					world.events.Stop()
				}

				world.publish(t, replay, 1)
				world.events.Start()
				world.let(stage.Delay())
				world.assertNotified(t, world.publisher.Publications(replay))
				world.shutdown(t)
			})
		})
	}
}

func TestAMessageThatIsNoMatchEventGoesToTheDeadLettersAtOnce(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		malformed := domain.MatchEventMessage{Key: string(replay), Index: "2", Value: []byte("{"), PublishedAt: startOfTheTest}
		world.start()
		world.publish(t, replay, 1)

		if err := world.publisher.PublishMessage(t.Context(), malformed); err != nil {
			t.Fatal(err)
		}

		world.publish(t, replay, 3)

		world.assertStored(t, replay, 1, 3)
		world.assertDeadLetters(t, domain.FailedMatchEvent{Message: malformed, Cause: domain.CauseOutsideSchema, Attempts: 1, FailedAt: world.clock.Now()})
		world.assertSettled(t, counts{stored: 2, dead(domain.CauseOutsideSchema): 1})
		world.assertLogged(t, "level=ERROR", "cause=outside-schema", "attempts=1", "stage=main")
		world.shutdown(t)
	})
}

func TestAMessageThatIsNoMatchEventNeverWaitsInARetryStage(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		malformed := domain.MatchEventMessage{Key: string(replay), Value: []byte("{")}
		failed := domain.NewFailedMatchEvent(malformed, domain.SecondRetry, domain.CauseUnexpected, world.clock.Now())

		if err := world.retries.Send(t.Context(), domain.LastRetry, failed); err != nil {
			t.Fatal(err)
		}

		world.start()
		synctest.Wait()

		world.assertDeadLetters(t, domain.FailedMatchEvent{Message: malformed, Cause: domain.CauseOutsideSchema, Attempts: 4, FailedAt: world.clock.Now()})
		world.shutdown(t)
	})
}

func TestAnEventThatAlwaysFailsGoesToTheDeadLettersAfterEveryRetry(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		fail  func(*world)
		cause domain.FailureCause
		logs  string
	}{
		"the store of the Replays is out": {func(w *world) { w.replays.Stop() }, domain.CauseDependencyUnavailable, "the dependency is out"},
		"the store of the events is out":  {func(w *world) { w.events.Stop() }, domain.CauseDependencyUnavailable, "the dependency is out"},
		"the store of the events fails in a way nobody expects": {
			func(w *world) { w.events.FailWith(errUnexpected) }, domain.CauseUnexpected, errUnexpected.Error(),
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t)
				published := world.clock.Now()
				message := messageOf(t, replay, 1)

				tt.fail(world)
				world.start()
				world.publish(t, replay, 1)

				for _, retry := range []struct {
					stage    domain.DeliveryStage
					failedAt time.Duration
				}{{domain.FirstRetry, 0}, {domain.SecondRetry, time.Second}, {domain.LastRetry, 11 * time.Second}} {
					failed := domain.FailedMatchEvent{Message: message, Cause: tt.cause, Attempts: int(retry.stage), FailedAt: published.Add(retry.failedAt)}

					if got := world.retries.Sent(retry.stage); !reflect.DeepEqual(got, []domain.FailedMatchEvent{failed}) {
						t.Errorf("sent to %v = %+v, want only %+v", retry.stage, got, failed)
					}

					world.let(retry.stage.Delay() - time.Second)

					if next, left := retry.stage.Next(); left && len(world.retries.Sent(next)) > 0 {
						t.Errorf("tried at %v before its delay of %v", retry.stage, retry.stage.Delay())
					}

					world.assertDeadLetters(t)
					world.let(time.Second)
				}

				world.assertNotified(t)
				world.assertDeadLetters(t, domain.FailedMatchEvent{Message: message, Cause: tt.cause, Attempts: 4, FailedAt: published.Add(71 * time.Second)})
				world.assertSettled(t, counts{retried(domain.FirstRetry): 1, retried(domain.SecondRetry): 1, retried(domain.LastRetry): 1, dead(tt.cause): 1})
				world.assertLogged(t, "level=WARN", "level=ERROR", "stage=main", "stage=retry-60s", "cause="+string(tt.cause), "attempts=4", tt.logs)
				world.shutdown(t)
			})
		})
	}
}

func TestAnEventIsStoredByTheFirstRetryThatFindsTheStoreBack(t *testing.T) {
	t.Parallel()

	for stage, tt := range map[domain.DeliveryStage]struct {
		out  time.Duration
		want counts
	}{
		domain.FirstRetry:  {0, counts{stored: 1, retried(domain.FirstRetry): 1}},
		domain.SecondRetry: {time.Second, counts{stored: 1, retried(domain.FirstRetry): 1, retried(domain.SecondRetry): 1}},
		domain.LastRetry: {
			11 * time.Second,
			counts{stored: 1, retried(domain.FirstRetry): 1, retried(domain.SecondRetry): 1, retried(domain.LastRetry): 1},
		},
	} {
		t.Run(stage.String(), func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t)
				world.events.Stop()
				world.start()
				world.publish(t, replay, 1)
				world.let(tt.out)
				world.events.Start()
				world.let(stage.Delay() - time.Second)
				world.assertStored(t, replay)
				world.assertNotified(t)
				world.let(time.Second)

				world.assertStored(t, replay, 1)
				world.assertNotified(t, world.publisher.Publications(replay))
				world.assertDeadLetters(t)
				world.assertSettled(t, tt.want)
				world.shutdown(t)
			})
		})
	}
}

func TestTheOtherEventsAreStoredWhileOneWaitsForItsRetryAndTheLateGoalCountsOnArrival(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		goal := domain.MatchEvent{Replay: replay, Index: 2, Type: domain.EventShot, Team: domain.SideHome, Shot: &domain.Shot{Outcome: domain.ShotGoal}}
		world.start()
		world.publish(t, replay, 1)
		world.events.Stop()
		world.publishEvent(t, goal)
		world.events.Start()
		world.publish(t, replay, 3, 4)
		world.publish(t, other, 1)

		world.assertStored(t, replay, 1, 3, 4)
		world.assertStored(t, other, 1)

		if got := world.scoreboard(t, replay, 4); got != (domain.Scoreboard{}) {
			t.Errorf("Scoreboard = %+v before the goal arrives, want no goal", got)
		}

		world.let(time.Second)

		world.assertStored(t, replay, 1, 2, 3, 4)

		if got, want := world.scoreboard(t, replay, 4), (domain.Scoreboard{Goals: domain.Goals{Home: 1}}); got != want {
			t.Errorf("Scoreboard = %+v once the goal arrived, want %+v", got, want)
		}

		world.shutdown(t)
	})
}

func TestAnEventWhoseReplayExpiresWhileItWaitsForItsRetryIsCountedAsExpired(t *testing.T) {
	t.Parallel()

	for name, indexes := range map[string][]int{"new": {2}, "repeated": {1}} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t)
				world.start()
				world.publish(t, replay, 1)
				world.clock.Advance(time.Hour - time.Second)
				world.events.Stop()
				world.publish(t, replay, indexes...)
				world.events.Start()
				world.let(time.Second)

				world.assertStored(t, replay)
				world.assertDeadLetters(t)
				world.assertSettled(t, counts{stored: 1, expired: 1, retried(domain.FirstRetry): 1})
				world.shutdown(t)
			})
		})
	}
}

func TestAnEventStoredWithoutAnAnswerIsStoredOnceAndCountedAsRepeated(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		world.events.LoseAnswers()
		world.start()
		world.publish(t, replay, 1)
		world.events.Start()
		world.let(time.Second)

		world.assertStored(t, replay, 1)
		world.assertDeadLetters(t)
		world.assertSettled(t, counts{repeated: 1, retried(domain.FirstRetry): 1})
		world.assertNotified(t, world.publisher.Publications(replay))
		world.shutdown(t)
	})
}

func TestAFailedMessageIsHeldUntilTheBrokerTakesItOnce(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		message    domain.MatchEventMessage
		stop       func(*world)
		start      func(*world)
		sent       func(*world) []domain.FailedMatchEvent
		wantFailed domain.FailedMatchEvent
	}{
		"to a retry": {
			messageOf(t, replay, 1),
			func(w *world) { w.retries.Stop() },
			func(w *world) { w.retries.Start() },
			func(w *world) []domain.FailedMatchEvent { return w.retries.Sent(domain.FirstRetry) },
			domain.FailedMatchEvent{Message: messageOf(t, replay, 1), Cause: domain.CauseDependencyUnavailable, Attempts: 1, FailedAt: startOfTheTest},
		},
		"to the dead letters": {
			domain.MatchEventMessage{Key: string(replay)},
			func(w *world) { w.deadLetters.Stop() },
			func(w *world) { w.deadLetters.Start() },
			func(w *world) []domain.FailedMatchEvent { return w.deadLetters.Sent() },
			domain.FailedMatchEvent{Message: domain.MatchEventMessage{Key: string(replay), PublishedAt: startOfTheTest}, Cause: domain.CauseOutsideSchema, Attempts: 1, FailedAt: startOfTheTest},
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t)
				world.events.Stop()
				tt.stop(world)
				world.start()

				if err := world.publisher.PublishMessage(t.Context(), tt.message); err != nil {
					t.Fatal(err)
				}

				synctest.Wait()
				world.let(5 * time.Minute)

				if unsettled := world.subscription.Unsettled(domain.FirstDelivery); unsettled != 1 || len(world.counted()) > 0 {
					t.Errorf("%d messages are unsettled and %v counted, want 1 and none", unsettled, world.counted())
				}

				world.assertLogged(t, "failed match event not accepted, sending it again")

				tt.start(world)
				world.let(30 * time.Second)

				if got := tt.sent(world); !reflect.DeepEqual(got, []domain.FailedMatchEvent{tt.wantFailed}) {
					t.Errorf("sent %+v, want only %+v", got, tt.wantFailed)
				}

				if unsettled := world.subscription.Unsettled(domain.FirstDelivery); unsettled != 0 {
					t.Errorf("%d messages are unsettled once the broker took the failed one, want none", unsettled)
				}

				world.shutdown(t)
			})
		})
	}
}

func TestShutdownLeavesTheMessageWhereItIsForTheNextRun(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		prepare func(*testing.T, *world)
		stage   domain.DeliveryStage
		resume  func(*world)
	}{
		"while it waits for its retry": {
			func(t *testing.T, w *world) {
				w.events.Stop()
				w.publish(t, replay, 1)
			},
			domain.FirstRetry,
			func(w *world) { w.events.Start() },
		},
		"while the store does not answer": {
			func(t *testing.T, w *world) {
				w.events.Hang()
				w.publish(t, replay, 1)
			},
			domain.FirstDelivery,
			func(w *world) { w.events.Start() },
		},
		"while the broker takes no failed message": {
			func(t *testing.T, w *world) {
				w.events.Stop()
				w.retries.Stop()
				w.publish(t, replay, 1)
			},
			domain.FirstDelivery,
			func(w *world) {
				w.events.Start()
				w.retries.Start()
			},
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t)
				world.start()
				tt.prepare(t, world)

				sent := world.sent()
				world.shutdown(t)

				if unsettled := world.subscription.Unsettled(tt.stage); unsettled != 1 {
					t.Errorf("%d messages are unsettled at %v, want 1", unsettled, tt.stage)
				}

				if got := world.sent(); got != sent {
					t.Errorf("the shutdown sent %d failed messages, want none", got-sent)
				}

				tt.resume(world)
				world.start()
				world.let(time.Second)

				world.assertStored(t, replay, 1)
				world.assertDeadLetters(t)
				world.shutdown(t)
			})
		})
	}
}

func TestAStoreThatNeverAnswersFailsTheEventInsteadOfHoldingTheOthers(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		world.start()
		world.events.Hang()
		world.publish(t, replay, 1)

		<-time.After(10 * time.Second)
		synctest.Wait()

		if got := world.retries.Sent(domain.FirstRetry); len(got) != 1 || got[0].Cause != domain.CauseDependencyUnavailable {
			t.Errorf("sent to the first retry = %+v, want the event", got)
		}

		world.shutdown(t)
	})
}

func TestARetryDatedInTheFutureWaitsNoLongerThanItsDelay(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		failed := domain.NewFailedMatchEvent(messageOf(t, replay, 1), domain.FirstRetry, domain.CauseUnexpected, world.clock.Now().Add(time.Hour))

		if err := world.retries.Send(t.Context(), domain.SecondRetry, failed); err != nil {
			t.Fatal(err)
		}

		world.start()
		synctest.Wait()
		world.let(9 * time.Second)
		world.assertStored(t, replay)
		world.let(time.Second)
		world.assertStored(t, replay, 1)
		world.shutdown(t)
	})
}

func TestShutdownGivesUpAtItsDeadline(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		release := make(chan struct{})
		stuck := consumer.Start(world.ports(stuckSubscription{release}), slog.New(slog.DiscardHandler), world.observer())

		ctx, cancel := context.WithTimeout(t.Context(), time.Second)
		defer cancel()

		if err := stuck.Shutdown(ctx); err == nil {
			t.Error("Shutdown() = nil with an event still being stored, want an error")
		}

		close(release)
	})
}

type stuckSubscription struct {
	release <-chan struct{}
}

func (s stuckSubscription) Receive(ctx context.Context, _ domain.DeliveryStage, _ func(context.Context, domain.Delivery) error) error {
	<-s.release

	return ctx.Err()
}

type world struct {
	clock        *testsupport.FakeClock
	publisher    *testsupport.FakeMatchEventPublisher
	retries      *testsupport.FakeRetryQueue
	deadLetters  *testsupport.FakeDeadLetterQueue
	subscription *testsupport.FakeMatchEventSubscription
	replays      *testsupport.FakeReplayStore
	events       *testsupport.FakeMatchEventStore
	log          *bytes.Buffer
	consumer     *consumer.Consumer

	mu       sync.Mutex
	counts   counts
	notified []domain.Publication
	onNotify func(domain.Publication)
}

func newWorld(t *testing.T) *world {
	t.Helper()

	clock := testsupport.NewFakeClock(startOfTheTest)
	publisher, retries := testsupport.NewFakeMatchEventPublisher(clock), testsupport.NewFakeRetryQueue()
	w := &world{
		clock: clock, publisher: publisher, retries: retries, deadLetters: testsupport.NewFakeDeadLetterQueue(),
		subscription: testsupport.NewFakeMatchEventSubscription(publisher, retries),
		replays:      testsupport.NewFakeReplayStore(clock), events: testsupport.NewFakeMatchEventStore(clock),
		log: &bytes.Buffer{}, counts: counts{},
	}

	for _, id := range []domain.ReplayID{replay, other} {
		if err := w.replays.Create(t.Context(), domain.Replay{ID: id, State: domain.ReplayPlaying, ExpiresAt: clock.Now().Add(time.Hour)}); err != nil {
			t.Fatal(err)
		}
	}

	return w
}

func (w *world) ports(subscription domain.MatchEventSubscription) consumer.Ports {
	return consumer.Ports{
		Subscription: subscription, Replays: w.replays, Events: w.events, Retries: w.retries, DeadLetters: w.deadLetters, Clock: w.clock,
	}
}

func (w *world) observer() consumer.Observer {
	return consumer.Observer{
		Notified:     w.notify,
		Settled:      func(_ context.Context, outcome consumer.Outcome) { w.count(string(outcome)) },
		Retried:      func(_ context.Context, stage domain.DeliveryStage) { w.count(retried(stage)) },
		DeadLettered: func(_ context.Context, cause domain.FailureCause) { w.count(dead(cause)) },
	}
}

func (w *world) notify(_ context.Context, published domain.Publication) {
	w.mu.Lock()
	w.notified = append(w.notified, published)
	w.mu.Unlock()

	if w.onNotify != nil {
		w.onNotify(published)
	}
}

func (w *world) count(what string) {
	w.mu.Lock()
	defer w.mu.Unlock()

	w.counts[what]++
}

func (w *world) counted() counts {
	w.mu.Lock()
	defer w.mu.Unlock()

	return maps.Clone(w.counts)
}

func (w *world) start() {
	w.consumer = consumer.Start(w.ports(w.subscription), slog.New(slog.NewTextHandler(w.log, nil)), w.observer())
}

func (w *world) shutdown(t *testing.T) {
	t.Helper()

	if err := w.consumer.Shutdown(t.Context()); err != nil {
		t.Errorf("Shutdown() = %v", err)
	}
}

func (w *world) publish(t *testing.T, id domain.ReplayID, indexes ...int) {
	t.Helper()

	for _, index := range indexes {
		w.publishEvent(t, passOf(id, index))
	}
}

func (w *world) publishEvent(t *testing.T, event domain.MatchEvent) {
	t.Helper()

	if err := w.publisher.Publish(t.Context(), event); err != nil {
		t.Fatal(err)
	}

	synctest.Wait()
}

func passOf(id domain.ReplayID, index int) domain.MatchEvent {
	return domain.MatchEvent{Replay: id, Index: index, Type: domain.EventPass}
}

func messageOf(t *testing.T, id domain.ReplayID, index int) domain.MatchEventMessage {
	t.Helper()

	value, err := json.Marshal(passOf(id, index))
	if err != nil {
		t.Fatal(err)
	}

	return domain.MatchEventMessage{Key: string(id), Index: strconv.Itoa(index), Value: value, PublishedAt: startOfTheTest}
}

func (w *world) let(elapse time.Duration) {
	for range elapse / time.Second {
		w.clock.Advance(time.Second)
		synctest.Wait()
	}
}

func (w *world) sent() int {
	total := len(w.deadLetters.Sent())
	for _, stage := range domain.DeliveryStages()[1:] {
		total += len(w.retries.Sent(stage))
	}

	return total
}

func (w *world) stored(t *testing.T, id domain.ReplayID) []domain.MatchEvent {
	t.Helper()

	events, err := w.events.Events(t.Context(), id, 1, math.MaxInt32, 100)
	if err != nil {
		t.Fatal(err)
	}

	return events
}

func (w *world) scoreboard(t *testing.T, id domain.ReplayID, index int) domain.Scoreboard {
	t.Helper()

	return domain.ScoreboardAt(index, w.stored(t, id))
}

func (w *world) assertStored(t *testing.T, id domain.ReplayID, want ...int) {
	t.Helper()

	var got []int
	for _, event := range w.stored(t, id) {
		got = append(got, event.Index)
	}

	if !slices.Equal(got, want) {
		t.Errorf("stored the indexes %v, want %v", got, want)
	}
}

func (w *world) assertDeadLetters(t *testing.T, want ...domain.FailedMatchEvent) {
	t.Helper()

	if got := w.deadLetters.Sent(); !reflect.DeepEqual(got, want) {
		t.Errorf("dead letters = %+v, want %+v", got, want)
	}
}

func (w *world) assertSettled(t *testing.T, want counts) {
	t.Helper()

	for _, stage := range domain.DeliveryStages() {
		if unsettled := w.subscription.Unsettled(stage); unsettled != 0 {
			t.Errorf("%d messages are unsettled at %v, want none", unsettled, stage)
		}
	}

	if got := w.counted(); !maps.Equal(got, want) {
		t.Errorf("counted %v, want %v", got, want)
	}
}

func (w *world) assertNotified(t *testing.T, want ...[]domain.Publication) {
	t.Helper()

	w.mu.Lock()
	defer w.mu.Unlock()

	if want := slices.Concat(want...); len(w.notified) != len(want) || len(want) > 0 && !reflect.DeepEqual(w.notified, want) {
		t.Errorf("notified %v, want %v", w.notified, want)
	}
}

func (w *world) assertLogged(t *testing.T, want ...string) {
	t.Helper()

	log := w.log.String()
	for _, part := range want {
		if !strings.Contains(log, part) {
			t.Errorf("the log has no %q: %s", part, log)
		}
	}

	if strings.Contains(log, string(replay)) {
		t.Errorf("the log has the id of the Replay: %s", log)
	}
}
