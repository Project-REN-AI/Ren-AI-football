// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package consumer_test

import (
	"bytes"
	"context"
	"log/slog"
	"maps"
	"math"
	"reflect"
	"slices"
	"strings"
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

type counts map[consumer.Outcome]int

func TestStoresEachEventOnceAndCountsTheRepetitions(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		world.start()
		world.publish(t, replay, 1, 2, 1, 3, 2)
		world.publish(t, other, 1)

		world.assertStored(t, replay, 1, 2, 3)
		world.assertStored(t, other, 1)
		world.assertSettled(t, counts{consumer.Stored: 4, consumer.Repeated: 2})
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
		world.assertSettled(t, counts{consumer.Expired: 2})
		world.assertNotified(t)
		world.shutdown(t)
	})
}

func TestAnEventWhoseReplayExpiresWhileItsStoreIsOutIsCountedAsExpired(t *testing.T) {
	t.Parallel()

	for name, indexes := range map[string][]int{"new": {2}, "repeated": {1}} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t)
				world.start()
				world.publish(t, replay, 1)
				world.events.Stop()
				world.publish(t, replay, indexes...)
				world.let(time.Hour)
				world.events.Start()
				world.let(time.Minute)

				world.assertStored(t, replay)
				world.assertSettled(t, counts{consumer.Stored: 1, consumer.Expired: 1})
				world.shutdown(t)
			})
		})
	}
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

func TestAnEventIsSettledOnlyOnceItIsStored(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		stop, start func(*world)
	}{
		"the store of the Replays is out": {func(w *world) { w.replays.Stop() }, func(w *world) { w.replays.Start() }},
		"the store of the events is out":  {func(w *world) { w.events.Stop() }, func(w *world) { w.events.Start() }},
		"the answers of the store of the events are lost": {
			func(w *world) { w.events.LoseAnswers() }, func(w *world) { w.events.Start() },
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t)
				tt.stop(world)
				world.start()
				world.publish(t, replay, 1, 2)
				world.let(5 * time.Minute)

				world.assertNotified(t)

				if unsettled := world.subscription.Unsettled(); unsettled != 2 || len(world.settled) > 0 {
					t.Errorf("%d events are unsettled and %v counted, want 2 and none", unsettled, world.settled)
				}

				if log := world.log.String(); !strings.Contains(log, "dependency out, trying again") || strings.Contains(log, string(replay)) {
					t.Errorf("log = %s, want the retry without the id of the Replay", log)
				}

				tt.start(world)
				world.let(time.Minute)

				world.assertStored(t, replay, 1, 2)
				world.assertSettled(t, counts{consumer.Stored: 2})
				world.assertNotified(t, world.publisher.Publications(replay))
				world.shutdown(t)
			})
		})
	}
}

func TestTheNextRunStoresTheEventTheLastOneLeft(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		world.start()
		world.publish(t, replay, 1)
		world.events.Stop()
		world.publish(t, replay, 2, 3)
		world.shutdown(t)

		world.events.Start()
		world.start()
		synctest.Wait()

		world.assertStored(t, replay, 1, 2, 3)
		world.assertSettled(t, counts{consumer.Stored: 3})
		world.shutdown(t)
	})
}

func TestAMessageThatIsNoMatchEventHoldsOnlyItsReplay(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		world.start()
		world.publish(t, replay, 1)
		world.publisher.PublishMalformed(replay)
		world.publish(t, replay, 2)
		world.publish(t, other, 1, 2)

		world.assertStored(t, replay, 1)
		world.assertStored(t, other, 1, 2)

		if unsettled := world.subscription.Unsettled(); unsettled != 2 {
			t.Errorf("%d messages are unsettled, want the malformed one and the one after it", unsettled)
		}

		world.shutdown(t)
	})
}

func TestShutdownGivesUpAtItsDeadline(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		release := make(chan struct{})
		stuck := consumer.Start(stuckSubscription{release}, world.replays, world.events, world.clock, slog.New(slog.DiscardHandler), world.notify, world.observe)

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

func (s stuckSubscription) Receive(ctx context.Context, _ func(context.Context, domain.Publication) error) error {
	<-s.release

	return ctx.Err()
}

type world struct {
	clock        *testsupport.FakeClock
	publisher    *testsupport.FakeMatchEventPublisher
	subscription *testsupport.FakeMatchEventSubscription
	replays      *testsupport.FakeReplayStore
	events       *testsupport.FakeMatchEventStore
	log          *bytes.Buffer
	settled      counts
	notified     []domain.Publication
	onNotify     func(domain.Publication)
	consumer     *consumer.Consumer
}

func newWorld(t *testing.T) *world {
	t.Helper()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	publisher := testsupport.NewFakeMatchEventPublisher(clock)
	w := &world{
		clock: clock, publisher: publisher, subscription: testsupport.NewFakeMatchEventSubscription(publisher),
		replays: testsupport.NewFakeReplayStore(clock), events: testsupport.NewFakeMatchEventStore(clock),
		log: &bytes.Buffer{}, settled: counts{},
	}

	for _, id := range []domain.ReplayID{replay, other} {
		if err := w.replays.Create(t.Context(), domain.Replay{ID: id, State: domain.ReplayPlaying, ExpiresAt: clock.Now().Add(time.Hour)}); err != nil {
			t.Fatal(err)
		}
	}

	return w
}

func (w *world) notify(_ context.Context, published domain.Publication) {
	w.notified = append(w.notified, published)

	if w.onNotify != nil {
		w.onNotify(published)
	}
}

func (w *world) observe(_ context.Context, outcome consumer.Outcome) { w.settled[outcome]++ }

func (w *world) start() {
	w.consumer = consumer.Start(w.subscription, w.replays, w.events, w.clock, slog.New(slog.NewTextHandler(w.log, nil)), w.notify, w.observe)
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
		if err := w.publisher.Publish(t.Context(), domain.MatchEvent{Replay: id, Index: index, Type: domain.EventPass}); err != nil {
			t.Fatal(err)
		}
	}

	synctest.Wait()
}

func (w *world) let(elapse time.Duration) {
	for range elapse / time.Second {
		w.clock.Advance(time.Second)
		synctest.Wait()
	}
}

func (w *world) assertStored(t *testing.T, id domain.ReplayID, want ...int) {
	t.Helper()

	events, err := w.events.Events(t.Context(), id, 1, math.MaxInt32, 100)
	if err != nil {
		t.Fatal(err)
	}

	var got []int
	for _, event := range events {
		got = append(got, event.Index)
	}

	if !slices.Equal(got, want) {
		t.Errorf("stored the indexes %v, want %v", got, want)
	}
}

func (w *world) assertSettled(t *testing.T, want counts) {
	t.Helper()

	if unsettled := w.subscription.Unsettled(); unsettled != 0 || !maps.Equal(w.settled, want) {
		t.Errorf("settled %v with %d left, want %v and none", w.settled, unsettled, want)
	}
}

func (w *world) assertNotified(t *testing.T, want ...[]domain.Publication) {
	t.Helper()

	if want := slices.Concat(want...); len(w.notified) != len(want) || len(want) > 0 && !reflect.DeepEqual(w.notified, want) {
		t.Errorf("notified %v, want %v", w.notified, want)
	}
}

func TestAnEventIsNotifiedOnceItIsStoredAndBeforeItIsSettled(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t)
		world.onNotify = func(published domain.Publication) {
			stored, err := world.events.Contains(t.Context(), published.Event.Replay, published.Event.Index)
			if unsettled := world.subscription.Unsettled(); err != nil || !stored || unsettled != 1 {
				t.Errorf("notified with the event stored = %v, %v, and %d unsettled, want it stored and unsettled", stored, err, unsettled)
			}
		}
		world.start()
		world.publish(t, replay, 1)
		world.assertNotified(t, world.publisher.Publications(replay))
		world.shutdown(t)
	})
}
