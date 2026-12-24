// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package producer_test

import (
	"bytes"
	"context"
	"errors"
	"log/slog"
	"reflect"
	"slices"
	"strings"
	"sync"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/producer"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	match  domain.MatchID  = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d"
	player domain.PlayerID = "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d"

	firstReplay domain.ReplayID = "00000000-0000-4000-8000-000000000001"

	tick     = 100 * time.Millisecond
	patience = 10 * time.Minute

	maxActive = 3
)

func TestPublishesInTheOrderOfTheIndexAtTheRhythmOfTheMatch(t *testing.T) {
	t.Parallel()

	twoPeriods := []testsupport.EventTime{at(1, 0), at(1, 3000), at(1, 9000), at(1, 6000), at(1, 9000), at(1, 12000), at(2, 0), at(2, 6000)}

	for name, tt := range map[string]struct {
		speed domain.Speed
		times []testsupport.EventTime
		want  []time.Duration
	}{
		"late times, ties and a second period":           {1, twoPeriods, seconds(0, 3, 9, 9, 9, 12, 12, 18)},
		"twice as fast":                                  {2, twoPeriods, seconds(0, 1.5, 4.5, 4.5, 4.5, 6, 6, 9)},
		"thirty times as fast":                           {30, twoPeriods, seconds(0, 0.1, 0.3, 0.3, 0.3, 0.4, 0.4, 0.6)},
		"a period whose first event is not at its start": {1, []testsupport.EventTime{at(1, 1000), at(1, 2000), at(2, 5000)}, seconds(1, 2, 7)},
		"an event of a period that ended":                {1, []testsupport.EventTime{at(1, 2000), at(2, 1000), at(1, 60000), at(2, 3000)}, seconds(2, 3, 3, 5)},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, tt.times...)
				id := world.create(t, tt.speed)
				begun := world.clock.Now()

				world.let(20 * time.Second)

				if got := world.publishedAt(id, begun); !reflect.DeepEqual(got, tt.want) {
					t.Errorf("published at %v, want %v", got, tt.want)
				}

				world.assertPublishedOnce(t, id, len(tt.times))
				world.assertProgress(t, id, domain.ReplayCompleted, len(tt.times))
			})
		})
	}
}

func TestEachPublicationIsToldEvenIfItsPositionIsNotKept(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		id := world.create(t, domain.RealTime)
		world.let(tick)

		world.publisher.Stop()
		world.let(time.Second)
		world.assertToldPublished(t, id, 1)

		world.store.Stop()
		world.publisher.Start()
		world.let(5 * time.Second)
		world.assertToldPublished(t, id, 1, 2)

		world.store.Start()
		world.let(time.Minute)
		world.assertToldPublished(t, id, 1, 2, 3)
	})
}

func TestAReplayPlaysUntilItsLastEvent(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, at(1, 0), at(1, 5000))
		id := world.create(t, domain.RealTime)

		world.let(4 * time.Second)
		world.assertPublishedOnce(t, id, 1)
		world.assertProgress(t, id, domain.ReplayPlaying, 1)

		world.let(time.Second)
		world.assertPublishedOnce(t, id, 2)
		world.assertProgress(t, id, domain.ReplayCompleted, 2)
	})
}

func TestReplaysPlayAtTheSameTimeEachAtItsSpeed(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, at(1, 0), at(1, 10000))
		slow, fast := world.create(t, 1), world.create(t, 10)
		world.producer.Start(slow)

		world.let(time.Second)
		world.assertPublishedOnce(t, slow, 1)
		world.assertPublishedOnce(t, fast, 2)

		world.let(9 * time.Second)
		world.assertPublishedOnce(t, slow, 2)
	})
}

func TestAnotherRunGoesOnFromThePositionWithTheSameVersions(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, at(1, 0), at(1, 4000), at(1, 6000))
		id := world.create(t, 2)
		done := world.create(t, 30)

		world.let(2 * time.Second)
		world.shutdown(t)
		world.clock.Advance(time.Hour)
		world.matches.IngestEvents(t, match, 9)

		world.restart(t)
		resumed := world.clock.Now()
		world.let(5 * time.Second)

		if got, want := world.publishedAt(id, resumed), seconds(-3602, -3600, 1); !reflect.DeepEqual(got, want) {
			t.Errorf("published at %v from the restart, want %v", got, want)
		}

		world.assertPublishedOnce(t, id, 3)
		world.assertPublishedOnce(t, done, 3)
		world.assertProgress(t, id, domain.ReplayCompleted, 3)
	})
}

func TestTheNextEventWaitsForTheBrokerAndTheRhythmGoesOnWithoutARush(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(6)...)
		id := world.create(t, domain.RealTime)
		begun := world.clock.Now()

		world.let(1500 * time.Millisecond)
		world.publisher.Stop()
		world.let(10 * time.Second)
		world.assertPublishedOnce(t, id, 2)
		world.assertProgress(t, id, domain.ReplayPlaying, 2)

		world.publisher.Start()
		world.let(time.Minute)

		world.assertPublishedOnce(t, id, 6)
		world.assertGaps(t, id, begun, 2, time.Second)
		world.assertLogged(t, "publish the match event", "the dependency is out")
	})
}

func TestTheNextEventWaitsForThePositionToBeKept(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(5)...)
		id := world.create(t, domain.RealTime)
		begun := world.clock.Now()

		world.let(1500 * time.Millisecond)
		world.store.Stop()
		world.let(20 * time.Second)

		if published := len(world.publisher.Publications(id)); published != 3 {
			t.Errorf("%d events were published with the store out, want 3: the one it did not keep and no other", published)
		}

		world.store.Start()
		world.let(time.Minute)

		world.assertPublishedOnce(t, id, 5)
		world.assertGaps(t, id, begun, 3, time.Second)
		world.assertProgress(t, id, domain.ReplayCompleted, 5)
	})
}

func TestACrashBetweenThePublicationAndThePositionRepeatsOneEventAndLosesNone(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(4)...)
		id := world.create(t, domain.RealTime)

		world.let(1500 * time.Millisecond)
		world.store.Stop()
		world.let(time.Second)
		world.shutdown(t)

		world.store.Start()
		world.restart(t)
		world.let(time.Minute)

		var indexes []int
		for _, published := range world.publisher.Publications(id) {
			indexes = append(indexes, published.Event.Index)
		}

		if want := []int{1, 2, 3, 3, 4}; !reflect.DeepEqual(indexes, want) {
			t.Errorf("published the indexes %v, want %v", indexes, want)
		}
	})
}

func TestResumesOnceTheDependenciesAnswer(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		id := world.create(t, domain.RealTime)
		world.let(tick)
		world.shutdown(t)

		world.store.Stop()
		world.matches.Stop(t)
		world.restart(t)
		world.let(5 * time.Second)
		world.store.Start()
		world.let(30 * time.Second)
		world.assertPublishedOnce(t, id, 1)

		world.matches.Start(t)
		world.let(time.Minute)
		world.assertPublishedOnce(t, id, 3)
		world.assertLogged(t, "list the active replays", "the dependency is out")
		world.assertLogged(t, "read the match events", "the dependency is out")
	})
}

func TestACreationTheStoreDidNotConfirmLeavesNothingToPlay(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		world.store.LoseAnswers()

		_, err := world.replays().Create(t.Context(), match, domain.RealTime)

		var refused *domain.DomainError
		if !errors.As(err, &refused) || refused.Code() != domain.DependencyUnavailableCode {
			t.Fatalf("Create() = %v, want %s", err, domain.DependencyUnavailableCode)
		}

		world.let(3 * time.Second)
		world.store.Start()
		world.let(time.Minute)
		world.shutdown(t)
		world.restart(t)
		world.let(time.Minute)

		if kept := world.store.Len(); kept != 0 {
			t.Errorf("%d Replays were kept, want none", kept)
		}

		if published := len(world.publisher.Publications(firstReplay)); published != 0 {
			t.Errorf("%d events of the refused Replay were published, want none", published)
		}
	})
}

func TestARefusedReplayIsNotPlayedByAResumeThatStillWaitsForTheStore(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(10)...)
		world.shutdown(t)
		world.store.LoseAnswers()
		world.restart(t)
		world.let(3500 * time.Millisecond)

		if _, err := world.replays().Create(t.Context(), match, domain.RealTime); err == nil {
			t.Fatal("Create() = nil with the answer lost, want an error")
		}

		world.let(3300 * time.Millisecond)
		world.store.Start()
		world.let(time.Minute)

		if published, kept := len(world.publisher.Publications(firstReplay)), world.store.Len(); published != 0 || kept != 0 {
			t.Errorf("%d events of the refused Replay were published and %d Replays were kept, want none", published, kept)
		}
	})
}

func TestDiscardStopsAReplayThatIsPlaying(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(10)...)
		id := world.create(t, domain.RealTime)
		world.let(1500 * time.Millisecond)

		world.producer.Discard(id)
		world.let(time.Minute)

		if published, kept := len(world.publisher.Publications(id)), world.store.Len(); published != 2 || kept != 0 {
			t.Errorf("%d events were published and %d Replays were kept, want 2 and none", published, kept)
		}

		for range maxActive {
			world.createUnwatched(t, domain.RealTime)
		}
	})
}

func TestStopsAReplayThatCannotGoOn(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		stop func(*testing.T, *world, domain.ReplayID)
		want string
	}{
		"it expired while the broker was out": {func(t *testing.T, w *world, _ domain.ReplayID) {
			t.Helper()
			w.publisher.Stop()
			w.let(5 * time.Second)
			w.clock.Advance(24 * time.Hour)
			w.let(tick)
			w.publisher.Start()
		}, "the replay expired"},
		"its events do not translate any more": {func(t *testing.T, w *world, id domain.ReplayID) {
			t.Helper()
			w.shutdown(t)
			w.matches.SpoilEvents(t, match)
			w.restart(t)
		}, "unknown type"},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, everySecond(3)...)
				id := world.create(t, domain.RealTime)
				world.let(tick)

				tt.stop(t, world, id)
				world.let(time.Minute)

				world.assertPublishedOnce(t, id, 1)
				world.assertLogged(t, "replay stopped", tt.want)
				world.assertTold(t, id, domain.ReplayPlaying, domain.ReplayEnded)

				world.assertNoneLeftActive(t)
			})
		})
	}
}

func TestTheCauseThatStopsAReplayIsLoggedEvenWithTheStoreOut(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		id := world.create(t, domain.RealTime)
		world.let(tick)
		world.shutdown(t)

		world.matches.SpoilEvents(t, match)
		world.matches.Stop(t)
		world.restart(t)
		world.store.Stop()
		world.matches.Start(t)
		world.let(time.Minute)

		world.assertLogged(t, "replay stopped", "unknown type")
		world.assertLogged(t, "save the progress of the replay", "the dependency is out")

		world.store.Start()
		world.let(time.Minute)
		world.assertProgress(t, id, domain.ReplayEnded, 1)

		if logged := strings.Count(world.log.String(), "replay stopped"); logged != 1 {
			t.Errorf("the cause was logged %d times, want once:\n%s", logged, world.log)
		}
	})
}

func TestShutdownKeepsThePositionOfTheEventTheBrokerConfirmsMeanwhile(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		world.produceWith(confirmsLate{world.publisher})
		id := world.create(t, domain.RealTime)
		synctest.Wait()

		world.shutdown(t)

		world.assertPublishedOnce(t, id, 1)
		world.assertProgress(t, id, domain.ReplayPlaying, 1)
	})
}

type confirmsLate struct {
	publisher domain.MatchEventPublisher
}

func (p confirmsLate) Publish(ctx context.Context, event domain.MatchEvent) error {
	<-ctx.Done()

	return p.publisher.Publish(context.WithoutCancel(ctx), event)
}

func TestShutdownGivesUpWaitingWhenItsContextIsDone(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stuck := &stuckPublisher{release: make(chan struct{})}
		world := newWorld(t, everySecond(1)...)
		world.produceWith(stuck)
		world.create(t, domain.RealTime)
		synctest.Wait()

		ctx, cancel := context.WithTimeout(t.Context(), time.Second)
		defer cancel()

		if err := world.producer.Shutdown(ctx); !errors.Is(err, context.DeadlineExceeded) {
			t.Errorf("Shutdown() = %v, want %v", err, context.DeadlineExceeded)
		}

		close(stuck.release)
	})
}

type stuckPublisher struct {
	release chan struct{}
}

func (p *stuckPublisher) Publish(context.Context, domain.MatchEvent) error {
	<-p.release

	return nil
}

type world struct {
	clock     *testsupport.FakeClock
	matches   *testsupport.FakeMatchSource
	store     *testsupport.FakeReplayStore
	publisher *testsupport.FakeMatchEventPublisher
	producer  *producer.Producer
	ids       *testsupport.FakeReplayIDGenerator
	log       *bytes.Buffer
	audience  *domain.Audience
	roster    *domain.Roster
	leave     map[domain.ReplayID]func()

	mu        sync.Mutex
	told      map[domain.ReplayID][]domain.ReplayState
	published map[domain.ReplayID][]int
}

func newWorld(t *testing.T, times ...testsupport.EventTime) *world {
	t.Helper()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	world := &world{
		clock:     clock,
		matches:   testsupport.NewFakeMatchSource(),
		store:     testsupport.NewFakeReplayStore(clock),
		publisher: testsupport.NewFakeMatchEventPublisher(clock),
		ids:       &testsupport.FakeReplayIDGenerator{},
		log:       &bytes.Buffer{},
		leave:     map[domain.ReplayID]func(){},
		told:      map[domain.ReplayID][]domain.ReplayState{},
		published: map[domain.ReplayID][]int{},
	}
	world.matches.Link(t, match, player)
	world.matches.IngestEventsAt(t, match, times...)
	world.restart(t)
	t.Cleanup(func() { world.shutdown(t) })

	return world
}

func (w *world) restart(t *testing.T) {
	t.Helper()

	w.audience = domain.NewAudience(w.clock)
	for id := range w.leave {
		w.watch(id)
	}

	w.produceWith(w.publisher)
	w.producer.Resume()
	synctest.Wait()
}

func (w *world) produceWith(publisher domain.MatchEventPublisher) { w.produce(publisher, w.store) }

func (w *world) keepIn(store domain.ReplayStore) { w.produce(w.publisher, store) }

func (w *world) produce(publisher domain.MatchEventPublisher, store domain.ReplayStore) {
	w.roster = domain.NewRoster(store, w.clock, maxActive)
	w.producer = producer.New(w.matches, store, publisher, w.audience, w.roster, w.clock, slog.New(slog.NewTextHandler(w.log, nil)), patience,
		func(id domain.ReplayID, index int) {
			w.mu.Lock()
			defer w.mu.Unlock()

			w.published[id] = append(w.published[id], index)
		},
		func(id domain.ReplayID, state domain.ReplayState) {
			w.mu.Lock()
			defer w.mu.Unlock()

			w.told[id] = append(w.told[id], state)
		})
}

func (w *world) watch(id domain.ReplayID) { w.leave[id] = w.audience.Join(id) }

func (w *world) stopWatching(id domain.ReplayID) {
	w.leave[id]()
	delete(w.leave, id)
	synctest.Wait()
}

func (w *world) assertTold(t *testing.T, id domain.ReplayID, want ...domain.ReplayState) {
	t.Helper()

	w.mu.Lock()
	defer w.mu.Unlock()

	if !slices.Equal(w.told[id], want) {
		t.Errorf("told the states %v, want %v", w.told[id], want)
	}
}

func (w *world) assertToldPublished(t *testing.T, id domain.ReplayID, want ...int) {
	t.Helper()

	w.mu.Lock()
	defer w.mu.Unlock()

	if !slices.Equal(w.published[id], want) {
		t.Errorf("told the publications %v, want %v", w.published[id], want)
	}
}

func (w *world) shutdown(t *testing.T) {
	t.Helper()

	stopped := make(chan error, 1)

	go func() { stopped <- w.producer.Shutdown(context.WithoutCancel(t.Context())) }()

	synctest.Wait()

	if err := <-stopped; err != nil {
		t.Errorf("Shutdown() = %v", err)
	}
}

func (w *world) create(t *testing.T, speed domain.Speed) domain.ReplayID {
	t.Helper()

	id := w.createUnwatched(t, speed)
	w.watch(id)

	return id
}

func (w *world) createUnwatched(t *testing.T, speed domain.Speed) domain.ReplayID {
	t.Helper()

	replay, err := w.replays().Create(t.Context(), match, speed)
	if err != nil {
		t.Fatal(err)
	}

	return replay.ID
}

func (w *world) replays() *domain.Replays {
	return domain.NewReplays(w.matches, w.store, testsupport.NewFakeMatchEventStore(w.clock), w.clock, w.ids, w.roster,
		domain.ReplayPlayer{Start: w.producer.Start, Discard: w.producer.Discard, Command: w.producer.Command})
}

func (w *world) let(elapse time.Duration) {
	synctest.Wait()

	for range elapse / tick {
		w.clock.Advance(tick)
		synctest.Wait()
	}
}

func (w *world) publishedAt(id domain.ReplayID, from time.Time) []time.Duration {
	var instants []time.Duration
	for _, published := range w.publisher.Publications(id) {
		instants = append(instants, published.At.Sub(from))
	}

	return instants
}

func (w *world) assertPublishedOnce(t *testing.T, id domain.ReplayID, count int) {
	t.Helper()

	replay, err := w.store.Get(t.Context(), id)
	if err != nil {
		replay = domain.Replay{ID: id}
	}

	published := w.publisher.Publications(id)
	if len(published) != count {
		t.Fatalf("%d events were published, want %d", len(published), count)
	}

	for i, publication := range published {
		if event := publication.Event; event.Index != i+1 || (err == nil && event.TotalEvents != replay.TotalEvents) {
			t.Errorf("publication %d has the event %d of %d", i+1, event.Index, event.TotalEvents)
		}
	}
}

func (w *world) assertGaps(t *testing.T, id domain.ReplayID, from time.Time, after int, want time.Duration) {
	t.Helper()

	instants := w.publishedAt(id, from)
	for i := after + 1; i < len(instants); i++ {
		if gap := instants[i] - instants[i-1]; gap != want {
			t.Errorf("event %d came %v after the one before it, want %v; published at %v", i+1, gap, want, instants)
		}
	}
}

func (w *world) assertProgress(t *testing.T, id domain.ReplayID, state domain.ReplayState, position int) {
	t.Helper()

	replay, err := w.store.Get(t.Context(), id)
	if err != nil || replay.State != state || replay.Position != position {
		t.Errorf("the store has %s at %d, %v, want %s at %d", replay.State, replay.Position, err, state, position)
	}
}

func (w *world) assertNoneLeftActive(t *testing.T) {
	t.Helper()

	for id := range w.leave {
		w.stopWatching(id)
	}

	w.let(patience + tick)

	standings, err := w.store.Standings(t.Context())
	if err != nil {
		t.Fatal(err)
	}

	for _, standing := range standings {
		if standing.State.Active() {
			t.Errorf("a Replay is still %s, with nobody left to play it", standing.State)
		}
	}
}

func (w *world) assertLogged(t *testing.T, fragments ...string) {
	t.Helper()

	for line := range strings.Lines(w.log.String()) {
		missing := false
		for _, fragment := range fragments {
			missing = missing || !strings.Contains(line, fragment)
		}

		if !missing {
			return
		}
	}

	t.Errorf("no log line has %q:\n%s", fragments, w.log)
}

func at(period int, time domain.PeriodTime) testsupport.EventTime {
	return testsupport.EventTime{Period: period, Time: time}
}

func everySecond(count int) []testsupport.EventTime {
	times := make([]testsupport.EventTime, count)
	for i := range times {
		times[i] = at(1, domain.PeriodTime(1000*i))
	}

	return times
}

func seconds(values ...float64) []time.Duration {
	durations := make([]time.Duration, len(values))
	for i, value := range values {
		durations[i] = time.Duration(value * float64(time.Second))
	}

	return durations
}
