// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package producer_test

import (
	"context"
	"math/rand/v2"
	"reflect"
	"sync"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestAReplayWaitsForItsFirstViewerToPublish(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		id := world.createUnwatched(t, domain.RealTime)

		world.let(9 * time.Minute)
		world.assertPublishedOnce(t, id, 0)
		world.assertProgress(t, id, domain.ReplayPaused, 0)

		begun := world.clock.Now()
		world.watch(id)
		world.let(3 * time.Second)

		if got, want := world.publishedAt(id, begun), seconds(0, 1, 2); !reflect.DeepEqual(got, want) {
			t.Errorf("published at %v from the first viewer, want %v", got, want)
		}

		world.assertProgress(t, id, domain.ReplayCompleted, 3)
		world.assertTold(t, id, domain.ReplayPlaying, domain.ReplayCompleted)
	})
}

func TestAReplayPausesWithoutViewersAndGoesOnFromTheSameInstantOfTheMatch(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, at(1, 0), at(1, 10_000), at(1, 12_000))
		id := world.create(t, domain.RealTime)
		second := world.audience.Join(id)
		begun := world.clock.Now()

		world.let(3 * time.Second)
		second()
		world.let(time.Second)
		world.assertProgress(t, id, domain.ReplayPlaying, 1)

		world.stopWatching(id)
		world.assertProgress(t, id, domain.ReplayPaused, 1)
		world.let(time.Minute)
		world.assertPublishedOnce(t, id, 1)

		world.watch(id)
		world.let(5 * time.Second)
		world.stopWatching(id)
		world.let(time.Minute)
		world.watch(id)
		world.let(10 * time.Second)

		if got, want := world.publishedAt(id, begun), seconds(0, 130, 132); !reflect.DeepEqual(got, want) {
			t.Errorf("published at %v, want %v: the pauses and nothing else added", got, want)
		}

		world.assertTold(t, id, domain.ReplayPlaying, domain.ReplayPaused, domain.ReplayPlaying, domain.ReplayPaused,
			domain.ReplayPlaying, domain.ReplayCompleted)
	})
}

func TestAReplayNobodyWatchesForTenMinutesEnds(t *testing.T) {
	t.Parallel()

	for name, leave := range map[string]func(*testing.T, *world) domain.ReplayID{
		"nobody ever came": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()

			return w.createUnwatched(t, domain.RealTime)
		},
		"the last viewer left": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()
			id := w.create(t, domain.RealTime)
			w.let(20 * time.Minute)
			w.stopWatching(id)

			return id
		},
		"a viewer came back at the last moment and left": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()
			id := w.create(t, domain.RealTime)
			w.stopWatching(id)
			w.let(patience - tick)
			w.watch(id)
			w.let(time.Second)
			w.stopWatching(id)

			return id
		},
		"the service started again": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()
			id := w.create(t, domain.RealTime)
			w.let(time.Second)
			w.stopWatching(id)
			w.let(9 * time.Minute)
			w.shutdown(t)
			w.restart(t)

			return id
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, at(1, 0), at(1, 3_000_000))
				id := leave(t, world)

				world.let(patience - tick)

				if replay, err := world.store.Get(t.Context(), id); err != nil || replay.State != domain.ReplayPaused {
					t.Errorf("before the deadline the Replay is %s, %v, want %s", replay.State, err, domain.ReplayPaused)
				}

				world.let(tick)

				if replay, err := world.store.Get(t.Context(), id); err != nil || replay.State != domain.ReplayEnded {
					t.Errorf("at the deadline the Replay is %s, %v, want %s", replay.State, err, domain.ReplayEnded)
				}

				published := len(world.publisher.Publications(id))
				world.watch(id)
				world.let(time.Hour)
				world.assertPublishedOnce(t, id, published)
			})
		})
	}
}

func TestAReplayLeftPlayingByACrashWaitsForAViewer(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(4)...)
		id := world.create(t, domain.RealTime)
		world.let(1500 * time.Millisecond)
		world.shutdown(t)
		world.assertProgress(t, id, domain.ReplayPlaying, 2)

		world.stopWatching(id)
		world.restart(t)
		world.let(time.Minute)
		world.assertProgress(t, id, domain.ReplayPaused, 2)

		world.watch(id)
		world.let(time.Minute)
		world.assertPublishedOnce(t, id, 4)
	})
}

func TestAReplayIsAbandonedWhateverIsOut(t *testing.T) {
	t.Parallel()

	for name, out := range map[string]struct {
		stop, start func(*testing.T, *world)
	}{
		"the broker": {
			func(_ *testing.T, w *world) { w.publisher.Stop() }, func(_ *testing.T, w *world) { w.publisher.Start() },
		},
		"the store": {
			func(_ *testing.T, w *world) { w.store.Stop() }, func(_ *testing.T, w *world) { w.store.Start() },
		},
		"the source of the events": {
			func(t *testing.T, w *world) {
				t.Helper()
				w.shutdown(t)
				w.matches.Stop(t)
				w.restart(t)
			},
			func(*testing.T, *world) {},
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, everySecond(100)...)
				id := world.create(t, domain.RealTime)
				world.let(1500 * time.Millisecond)

				out.stop(t, world)
				world.let(5 * time.Second)
				published := len(world.publisher.Publications(id))
				world.stopWatching(id)
				world.let(patience)
				out.start(t, world)
				world.let(time.Minute)

				if replay, err := world.store.Get(t.Context(), id); err != nil || replay.State != domain.ReplayEnded {
					t.Errorf("the Replay is %s, %v, want %s", replay.State, err, domain.ReplayEnded)
				}

				world.assertPublishedOnce(t, id, published)
			})
		})
	}
}

func TestViewersThatComeAndGoAtOnceNeitherLoseNorRepeatAnEvent(t *testing.T) {
	t.Parallel()

	seed := testsupport.Seed(t)

	synctest.Test(t, func(t *testing.T) {
		const total = 50

		world := newWorld(t, everySecond(total)...)
		id := world.createUnwatched(t, 10)

		var viewers sync.WaitGroup

		for viewer := range uint64(8) {
			viewers.Go(func() {
				random := rand.New(rand.NewPCG(uint64(seed), viewer))

				for range 40 {
					leave := world.audience.Join(id)
					_ = world.clock.WaitUntil(t.Context(), world.clock.Now().Add(time.Duration(random.IntN(5))*tick))

					leave()
					leave()
					_ = world.clock.WaitUntil(t.Context(), world.clock.Now().Add(time.Duration(random.IntN(20))*tick))
				}
			})
		}

		world.let(2 * time.Minute)
		viewers.Wait()
		world.watch(id)
		world.let(time.Minute)

		world.assertPublishedOnce(t, id, total)
		world.assertProgress(t, id, domain.ReplayCompleted, total)
	})
}

func TestAViewerThatLeavesDuringAPublicationDoesNotRepeatIt(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(2)...)
		slow := &heldPublisher{publisher: world.publisher, confirm: make(chan struct{})}
		world.produceWith(slow)

		id := world.create(t, domain.RealTime)
		synctest.Wait()
		world.stopWatching(id)
		close(slow.confirm)
		synctest.Wait()

		world.assertPublishedOnce(t, id, 1)
		world.assertProgress(t, id, domain.ReplayPaused, 1)
	})
}

type heldPublisher struct {
	publisher domain.MatchEventPublisher
	confirm   chan struct{}
}

func (p *heldPublisher) Publish(ctx context.Context, event domain.MatchEvent) error {
	select {
	case <-p.confirm:
		return p.publisher.Publish(ctx, event)
	case <-ctx.Done():
		return domain.DependencyUnavailable(ctx.Err())
	}
}
