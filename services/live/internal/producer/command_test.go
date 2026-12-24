// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package producer_test

import (
	"context"
	"errors"
	"fmt"
	"math/rand/v2"
	"reflect"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const commandLimit = 3 * time.Second

func TestARequestedPauseEndsOnlyByCommand(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(5)...)
		id := world.create(t, domain.RealTime)
		world.let(1500 * time.Millisecond)

		world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
		world.let(time.Minute)
		world.stopWatching(id)
		world.let(time.Minute)
		world.watch(id)
		world.let(time.Minute)
		world.assertPublishedOnce(t, id, 2)
		world.assertTold(t, id, domain.ReplayPlaying, domain.ReplayPaused)

		world.shutdown(t)
		world.restart(t)
		world.let(time.Minute)
		world.assertPublishedOnce(t, id, 2)
		world.assertProgress(t, id, domain.ReplayPaused, 2)

		world.expectObeyed(t, id, domain.ResumeCommand, domain.ReplayPlaying)
		world.let(time.Minute)
		world.assertPublishedOnce(t, id, 5)
		world.assertProgress(t, id, domain.ReplayCompleted, 5)
	})
}

func TestARequestedPauseKeepsTheInstantOfTheMatch(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, at(1, 0), at(1, 10_000), at(1, 12_000))
		id := world.create(t, domain.RealTime)
		begun := world.clock.Now()

		world.let(3 * time.Second)
		world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
		world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
		world.let(time.Minute)
		world.expectObeyed(t, id, domain.ResumeCommand, domain.ReplayPlaying)
		world.let(time.Second)
		world.expectObeyed(t, id, domain.ResumeCommand, domain.ReplayPlaying)
		world.let(time.Minute)

		if got, want := world.publishedAt(id, begun), seconds(0, 70, 72); !reflect.DeepEqual(got, want) {
			t.Errorf("published at %v, want %v: the pause and nothing else added", got, want)
		}
	})
}

func TestARequestedPauseGoesBackToTheLastEventOnlyAfterARestart(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		during func(*testing.T, *world)
		want   []time.Duration
	}{
		"the service runs": {func(*testing.T, *world) {}, seconds(-50, 10, 20)},
		"the service restarts": {func(t *testing.T, w *world) {
			t.Helper()
			w.shutdown(t)
			w.restart(t)
		}, seconds(-50, 60, 70)},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, at(1, 0), at(1, 60_000), at(1, 70_000))
				id := world.create(t, domain.RealTime)
				world.let(50 * time.Second)
				world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
				tt.during(t, world)

				resumed := world.clock.Now()
				world.expectObeyed(t, id, domain.ResumeCommand, domain.ReplayPlaying)
				world.let(2 * time.Minute)

				if got := world.publishedAt(id, resumed); !reflect.DeepEqual(got, tt.want) {
					t.Errorf("published at %v from the resume, want %v", got, tt.want)
				}
			})
		})
	}
}

func TestCommandsToAReplayNobodyWatches(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		commands  []domain.ReplayCommand
		published int
	}{
		"a resume leaves the pause by absence":    {[]domain.ReplayCommand{domain.ResumeCommand}, 3},
		"a pause outlives the absence":            {[]domain.ReplayCommand{domain.PauseCommand}, 0},
		"a resume undoes the pause, not absence":  {[]domain.ReplayCommand{domain.PauseCommand, domain.ResumeCommand}, 3},
		"a new speed leaves the pause by absence": {[]domain.ReplayCommand{domain.SpeedCommand(2)}, 3},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, everySecond(3)...)
				id := world.createUnwatched(t, domain.RealTime)
				synctest.Wait()

				for _, command := range tt.commands {
					world.expectObeyed(t, id, command, domain.ReplayPaused)
				}

				world.let(time.Minute)
				world.assertPublishedOnce(t, id, 0)

				world.watch(id)
				world.let(time.Minute)
				world.assertPublishedOnce(t, id, tt.published)
			})
		})
	}
}

func TestARequestedPauseIsAbandonedOnlyWithoutViewers(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		id := world.create(t, domain.RealTime)
		world.let(tick)
		world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)

		world.let(time.Hour)
		world.assertProgress(t, id, domain.ReplayPaused, 1)

		world.stopWatching(id)
		world.let(patience - tick)
		world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
		world.assertProgress(t, id, domain.ReplayPaused, 1)

		world.let(tick)
		world.assertProgress(t, id, domain.ReplayEnded, 1)
		world.expectRefused(t, id, domain.ResumeCommand, domain.ReplayNotActiveCode)
	})
}

func TestARequestedPauseLastsUntilTheReplayExpires(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		id := world.create(t, domain.RealTime)
		world.let(tick)
		world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)

		world.clock.Advance(24 * time.Hour)
		world.expectRefused(t, id, domain.ResumeCommand, domain.ReplayNotFoundCode)
		synctest.Wait()
		world.expectRefused(t, id, domain.ResumeCommand, domain.ReplayNotFoundCode)
		world.assertPublishedOnce(t, id, 1)
		world.assertTold(t, id, domain.ReplayPlaying, domain.ReplayPaused, domain.ReplayEnded)

		if log := world.log.String(); strings.Contains(log, "level=ERROR") {
			t.Errorf("the end of the Replay was logged as a failure:\n%s", log)
		}
	})
}

func TestTheSpeedChangesFromTheInstantOfTheMatch(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		change func(*testing.T, *world, domain.ReplayID)
		want   []time.Duration
	}{
		"faster while it plays": {func(t *testing.T, w *world, id domain.ReplayID) {
			t.Helper()
			w.expectSpeed(t, id, 2, domain.ReplayPlaying)
		}, seconds(0, 7, 12)},
		"faster and back at once": {func(t *testing.T, w *world, id domain.ReplayID) {
			t.Helper()
			w.expectSpeed(t, id, 2, domain.ReplayPlaying)
			w.expectSpeed(t, id, 1, domain.ReplayPlaying)
		}, seconds(0, 10, 20)},
		"during a requested pause": {func(t *testing.T, w *world, id domain.ReplayID) {
			t.Helper()
			w.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
			w.let(time.Minute)
			w.expectSpeed(t, id, 2, domain.ReplayPaused)
			w.let(time.Minute)
			w.expectObeyed(t, id, domain.ResumeCommand, domain.ReplayPlaying)
		}, seconds(0, 127, 132)},
		"while nobody watches": {func(t *testing.T, w *world, id domain.ReplayID) {
			t.Helper()
			w.stopWatching(id)
			w.expectSpeed(t, id, 2, domain.ReplayPaused)
			w.let(time.Minute)
			w.watch(id)
		}, seconds(0, 67, 72)},
		"before a restart": {func(t *testing.T, w *world, id domain.ReplayID) {
			t.Helper()
			w.expectSpeed(t, id, 2, domain.ReplayPlaying)
			w.shutdown(t)
			w.restart(t)
		}, seconds(0, 9, 14)},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, at(1, 0), at(1, 10_000), at(1, 20_000))
				id := world.create(t, domain.RealTime)
				begun := world.clock.Now()

				world.let(4 * time.Second)
				tt.change(t, world, id)
				world.let(time.Minute)

				if got := world.publishedAt(id, begun); !reflect.DeepEqual(got, tt.want) {
					t.Errorf("published at %v, want %v", got, tt.want)
				}
			})
		})
	}
}

func TestANewSpeedDoesNotRushTheEventsThatWaitedForTheBroker(t *testing.T) {
	t.Parallel()

	speeds := []domain.Speed{1, 2, 5, 10, 30}

	for _, from := range speeds {
		for _, to := range speeds {
			for _, late := range []time.Duration{500 * time.Millisecond, 5 * time.Second, 20 * time.Second} {
				t.Run(fmt.Sprintf("from %d to %d after %v", from, to, late), func(t *testing.T) {
					t.Parallel()

					synctest.Test(t, func(t *testing.T) {
						world := newWorld(t, at(1, 0), at(1, 60_000), at(1, 120_000), at(1, 180_000), at(1, 180_000), at(1, 240_000))
						id := world.create(t, from)
						begun := world.clock.Now()

						world.let(tick)
						world.publisher.Stop()
						world.let(time.Minute/time.Duration(from) - tick + late)
						world.publisher.Start()

						if _, err := world.command(t, id, domain.SpeedCommand(to)); err != nil {
							t.Fatal(err)
						}

						world.let(4 * time.Minute)

						back, minute := time.Minute/time.Duration(from)+late, time.Minute/time.Duration(to)
						want := []time.Duration{0, back, back + minute, back + 2*minute, back + 2*minute, back + 3*minute}

						if got := world.publishedAt(id, begun); !reflect.DeepEqual(got, want) {
							t.Errorf("published at %v, want %v", got, want)
						}
					})
				})
			}
		}
	}
}

func TestNoInterruptionOfAnOutageRushesTheEventsThatWaited(t *testing.T) {
	t.Parallel()

	const (
		events = 15
		gap    = 15 * time.Second

		pastTolerance = time.Second
	)

	outages := map[string]func(*world) (stop, start func()){
		"the broker refuses": func(w *world) (stop, start func()) { return w.publisher.Stop, w.publisher.Start },
		"the broker hangs": func(w *world) (stop, start func()) {
			broker := &hangingPublisher{publisher: w.publisher}
			w.produceWith(broker)

			return func() { broker.hangs.Store(true) }, func() { broker.hangs.Store(false) }
		},
		"the store is out": func(w *world) (stop, start func()) { return w.store.Stop, w.store.Start },
	}

	interruptions := map[string]func(t *testing.T, w *world, id domain.ReplayID, pause time.Duration){
		"a resume that changes nothing": func(t *testing.T, w *world, id domain.ReplayID, _ time.Duration) {
			t.Helper()
			w.send(t, id, domain.ResumeCommand)
		},
		"a pause": func(t *testing.T, w *world, id domain.ReplayID, pause time.Duration) {
			t.Helper()
			w.send(t, id, domain.PauseCommand)
			w.letBothClocks(pause)
			w.send(t, id, domain.ResumeCommand)
		},
		"an absence": func(t *testing.T, w *world, id domain.ReplayID, pause time.Duration) {
			t.Helper()
			w.stopWatching(id)
			w.letBothClocks(pause)
			w.watch(id)
			synctest.Wait()
		},
	}

	for _, speed := range []domain.Speed{1, 2, 5, 10, 30} {
		interruptions[fmt.Sprintf("a speed of %d", speed)] = func(t *testing.T, w *world, id domain.ReplayID, _ time.Duration) {
			t.Helper()
			w.send(t, id, domain.SpeedCommand(speed))
		}
	}

	for outage, breaking := range outages {
		for interruption, interrupt := range interruptions {
			for _, speed := range []domain.Speed{1, 5, 30} {
				t.Run(fmt.Sprintf("%s, %s at %d", outage, interruption, speed), func(t *testing.T) {
					t.Parallel()

					for index := range 8 {
						late := []time.Duration{pastTolerance, 20 * time.Second}[index%2]
						rest := []time.Duration{300, 900, 1500, 2500}[index/2] * time.Millisecond

						synctest.Test(t, func(t *testing.T) {
							times := make([]testsupport.EventTime, events)
							for index := range times {
								times[index] = at(1, domain.PeriodTime(index)*domain.PeriodTime(gap/time.Millisecond))
							}

							world := newWorld(t, times...)
							stop, start := breaking(world)
							id := world.create(t, speed)
							begun := world.clock.Now()

							world.letBothClocks(tick)
							stop()
							world.letBothClocks(gap/time.Duration(speed) + late)
							interrupt(t, world, id, 1500*time.Millisecond)
							world.letBothClocks(rest)
							start()
							world.letBothClocks(5 * time.Minute)

							published := world.publishedAt(id, begun)
							if len(published) != events {
								t.Fatalf("%d events published, want %d", len(published), events)
							}

							kept, err := world.store.Get(t.Context(), id)
							if err != nil {
								t.Fatal(err)
							}

							least := gap/time.Duration(max(speed, kept.Speed)) - tick
							for index := 1; index < events; index++ {
								if took := published[index] - published[index-1]; took < least {
									t.Fatalf("late for %v, back %v later: the event %d came %v after the one before, want at least %v: %v",
										late, rest, index+1, took, least, published)
								}
							}
						})
					}
				})
			}
		}
	}
}

type hangingPublisher struct {
	publisher domain.MatchEventPublisher
	hangs     atomic.Bool
}

func (p *hangingPublisher) Publish(ctx context.Context, event domain.MatchEvent) error {
	for p.hangs.Load() {
		select {
		case <-ctx.Done():
			return domain.DependencyUnavailable(ctx.Err())
		case <-time.After(time.Millisecond):
		}
	}

	return p.publisher.Publish(ctx, event)
}

func (w *world) send(t *testing.T, id domain.ReplayID, command domain.ReplayCommand) {
	t.Helper()

	go func() { _, _ = w.command(t, id, command) }()

	synctest.Wait()
}

func (w *world) letBothClocks(elapse time.Duration) {
	for range elapse / tick {
		<-time.After(tick)
		w.let(tick)
	}
}

func TestAnEndedReplayFreesItsPlaceAndTakesNoMoreCommands(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		id := world.create(t, domain.RealTime)

		for range maxActive - 1 {
			world.createUnwatched(t, domain.RealTime)
		}

		_, err := world.replays().Create(t.Context(), match, domain.RealTime)
		assertRefusal(t, err, domain.TooManyReplaysCode)

		world.let(tick)
		world.expectObeyed(t, id, domain.EndCommand, domain.ReplayEnded)
		world.createUnwatched(t, domain.RealTime)
		world.let(time.Minute)

		world.assertPublishedOnce(t, id, 1)
		world.assertProgress(t, id, domain.ReplayEnded, 1)

		for _, command := range everyCommand {
			world.expectRefused(t, id, command, domain.ReplayNotActiveCode)
		}
	})
}

func TestACompletedReplayFreesItsPlace(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(2)...)
		id := world.create(t, domain.RealTime)

		for range maxActive - 1 {
			world.createUnwatched(t, domain.RealTime)
		}

		world.let(time.Second)
		world.assertProgress(t, id, domain.ReplayCompleted, 2)
		world.createUnwatched(t, domain.RealTime)
		world.expectRefused(t, id, domain.PauseCommand, domain.ReplayNotActiveCode)
	})
}

func TestEveryReplayAboveTheLimitGoesOnAfterARestart(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(2)...)
		created := world.create(t, domain.RealTime)
		world.shutdown(t)

		template, err := world.store.Get(t.Context(), created)
		if err != nil {
			t.Fatal(err)
		}

		var left []domain.ReplayID

		for range maxActive + 2 {
			template.ID = world.ids.NewReplayID()
			template.Position = 0

			if err := world.store.Create(t.Context(), template); err != nil {
				t.Fatal(err)
			}

			left = append(left, template.ID)
		}

		world.restart(t)

		_, err = world.replays().Create(t.Context(), match, domain.RealTime)
		assertRefusal(t, err, domain.TooManyReplaysCode)

		for _, id := range left {
			world.watch(id)
		}

		world.let(time.Minute)

		for _, id := range left {
			world.assertProgress(t, id, domain.ReplayCompleted, 2)
		}

		world.createUnwatched(t, domain.RealTime)
	})
}

func TestNoReplayObeysWithoutExisting(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		discarded, expired := world.create(t, domain.RealTime), world.create(t, domain.RealTime)
		world.let(tick)
		world.producer.Discard(discarded)

		for _, id := range []domain.ReplayID{firstReplay[:35] + "9", discarded} {
			world.expectRefused(t, id, domain.PauseCommand, domain.ReplayNotFoundCode)
		}

		world.clock.Advance(24 * time.Hour)
		world.expectRefused(t, expired, domain.PauseCommand, domain.ReplayNotFoundCode)
	})
}

func TestCommandsWorkWhateverHoldsThePublication(t *testing.T) {
	t.Parallel()

	for name, hold := range map[string]func(*testing.T, *world) domain.ReplayID{
		"the broker refuses the event": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()
			w.publisher.Stop()
			id := w.create(t, domain.RealTime)
			w.let(20 * time.Second)

			return id
		},
		"the broker does not answer": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()
			w.produceWith(&heldPublisher{publisher: w.publisher, confirm: make(chan struct{})})
			id := w.create(t, domain.RealTime)
			w.let(tick)

			return id
		},
		"the source of the events is out": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()
			id := w.createUnwatched(t, domain.RealTime)
			w.let(tick)
			w.matches.Stop(t)
			w.watch(id)
			w.let(20 * time.Second)

			return id
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, everySecond(3)...)
				id := hold(t, world)

				world.expectSpeed(t, id, 5, domain.ReplayPlaying)
				world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
				world.expectObeyed(t, id, domain.ResumeCommand, domain.ReplayPlaying)
				world.expectObeyed(t, id, domain.EndCommand, domain.ReplayEnded)
				world.assertProgress(t, id, domain.ReplayEnded, 0)
			})
		})
	}
}

func TestACommandDoesNotCutAPublicationTheBrokerConfirmsSoon(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		slow := &heldPublisher{publisher: world.publisher, confirm: make(chan struct{})}
		world.produceWith(slow)
		id := world.create(t, domain.RealTime)
		synctest.Wait()

		confirming := time.AfterFunc(900*time.Millisecond, func() { close(slow.confirm) })
		defer confirming.Stop()

		world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
		world.assertPublishedOnce(t, id, 1)
		world.assertProgress(t, id, domain.ReplayPaused, 1)
	})
}

func TestACommandToAReplayThatCompletesMeanwhileIsRefused(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(1)...)
		last := &heldPublisher{publisher: world.publisher, confirm: make(chan struct{})}
		world.produceWith(last)
		id := world.create(t, domain.RealTime)
		synctest.Wait()

		confirming := time.AfterFunc(500*time.Millisecond, func() { close(last.confirm) })
		defer confirming.Stop()

		world.expectRefused(t, id, domain.PauseCommand, domain.ReplayNotActiveCode)
		world.assertProgress(t, id, domain.ReplayCompleted, 1)
	})
}

type hangingStore struct {
	*testsupport.FakeReplayStore

	hung chan struct{}
}

func (s *hangingStore) hangs(ctx context.Context) error {
	select {
	case <-s.hung:
		<-ctx.Done()

		return domain.DependencyUnavailable(ctx.Err())
	default:
		return nil
	}
}

func (s *hangingStore) Get(ctx context.Context, id domain.ReplayID) (domain.Replay, error) {
	if err := s.hangs(ctx); err != nil {
		return domain.Replay{}, err
	}

	return s.FakeReplayStore.Get(ctx, id)
}

func (s *hangingStore) SaveProgress(ctx context.Context, replay domain.Replay) error {
	if err := s.hangs(ctx); err != nil {
		return err
	}

	return s.FakeReplayStore.SaveProgress(ctx, replay)
}

func TestACommandFailsInTimeWithTheStoreOutAndWorksOnceItIsBack(t *testing.T) {
	t.Parallel()

	for name, waits := range map[string]func(*testing.T, *world) domain.ReplayID{
		"between two events": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()
			id := w.create(t, domain.RealTime)
			w.let(1500 * time.Millisecond)
			w.store.Stop()

			return id
		},
		"with a position to save for long": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()
			id := w.create(t, domain.RealTime)
			w.let(500 * time.Millisecond)
			w.store.Stop()
			w.let(40 * time.Second)

			return id
		},
		"before the Replay is read": func(t *testing.T, w *world) domain.ReplayID {
			t.Helper()
			id := w.create(t, domain.RealTime)
			w.let(1500 * time.Millisecond)
			w.shutdown(t)
			w.restart(t)
			w.shutdown(t)
			w.produceWith(w.publisher)

			if err := w.roster.Recall(t.Context()); err != nil {
				t.Fatal(err)
			}

			w.store.Stop()
			w.producer.Resume()
			w.let(40 * time.Second)

			return id
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, everySecond(10)...)
				id := waits(t, world)

				for range 2 {
					world.expectRefused(t, id, domain.PauseCommand, domain.DependencyUnavailableCode)
				}

				world.store.Start()
				world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
				world.assertPublishedOnce(t, id, 2)
				world.assertProgress(t, id, domain.ReplayPaused, 2)

				world.expectObeyed(t, id, domain.ResumeCommand, domain.ReplayPlaying)
				world.let(time.Minute)
				world.assertPublishedOnce(t, id, 10)
			})
		})
	}
}

func TestACommandWhoseCallerGaveUpBeforeItsTurnIsNotObeyed(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(3)...)
		id := world.create(t, domain.RealTime)
		world.let(500 * time.Millisecond)
		world.store.Stop()
		world.let(time.Second)

		world.expectRefused(t, id, domain.EndCommand, domain.DependencyUnavailableCode)
		world.store.Start()
		world.let(time.Minute)
		world.assertProgress(t, id, domain.ReplayCompleted, 3)
	})
}

func TestCommandsAreRefusedInTimeWithAStoreThatDoesNotAnswer(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(10)...)
		store := &hangingStore{FakeReplayStore: world.store, hung: make(chan struct{})}
		world.keepIn(store)

		id := world.create(t, domain.RealTime)
		world.let(1500 * time.Millisecond)
		close(store.hung)

		world.expectRefused(t, id, domain.PauseCommand, domain.DependencyUnavailableCode)
		world.expectRefused(t, "00000000-0000-4000-8000-000000000009", domain.PauseCommand, domain.DependencyUnavailableCode)
	})
}

func TestAShutdownAnswersACommandWithoutWaitingForTheStore(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(10)...)
		store := &hangingStore{FakeReplayStore: world.store, hung: make(chan struct{})}
		world.keepIn(store)

		id := world.create(t, domain.RealTime)
		world.let(1500 * time.Millisecond)
		close(store.hung)

		begun, answered := time.Now(), make(chan time.Duration, 1)

		go func() {
			_, err := world.producer.Command(t.Context(), id, domain.PauseCommand)
			assertRefusal(t, err, domain.DependencyUnavailableCode)

			answered <- time.Since(begun)
		}()

		synctest.Wait()
		world.shutdown(t)

		if took := <-answered; took > 0 {
			t.Errorf("the command was answered %v after the shutdown began, want at once", took)
		}
	})
}

func TestAShutdownAnswersTheCommandsThatWait(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(10)...)
		id := world.create(t, domain.RealTime)
		world.let(1500 * time.Millisecond)
		world.store.Stop()

		refused := make(chan error, 1)

		go func() {
			_, err := world.producer.Command(t.Context(), id, domain.PauseCommand)
			refused <- err
		}()

		synctest.Wait()

		begun := time.Now()
		world.shutdown(t)
		assertRefusal(t, <-refused, domain.DependencyUnavailableCode)

		if took := time.Since(begun); took > 0 {
			t.Errorf("the command and the shutdown took %v, want no wait", took)
		}

		world.store.Start()
		world.expectRefused(t, id, domain.PauseCommand, domain.DependencyUnavailableCode)
		world.restart(t)
		world.let(time.Minute)
		world.assertProgress(t, id, domain.ReplayCompleted, 10)
	})
}

func TestACommandBeforeTheReplaysAreResumedStartsItsOwn(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(4)...)
		id := world.create(t, domain.RealTime)
		world.let(1500 * time.Millisecond)
		world.shutdown(t)

		world.produceWith(world.publisher)
		world.expectObeyed(t, id, domain.PauseCommand, domain.ReplayPaused)
		world.producer.Resume()
		world.let(time.Minute)
		world.assertPublishedOnce(t, id, 2)

		world.expectObeyed(t, id, domain.ResumeCommand, domain.ReplayPlaying)
		world.let(time.Minute)
		world.assertPublishedOnce(t, id, 4)
	})
}

type staleStandings struct {
	*testsupport.FakeReplayStore

	asked   atomic.Bool
	release chan struct{}
}

func (s *staleStandings) Standings(ctx context.Context) ([]domain.ReplayStanding, error) {
	standings, err := s.FakeReplayStore.Standings(ctx)
	if !s.asked.Swap(true) {
		<-s.release
	}

	return standings, err
}

func TestAReplayEndedWhileTheOthersAreListedFreesItsPlace(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(4)...)
		id := world.create(t, domain.RealTime)

		for range maxActive - 1 {
			world.createUnwatched(t, domain.RealTime)
		}

		world.shutdown(t)

		store := &staleStandings{FakeReplayStore: world.store, release: make(chan struct{})}
		world.keepIn(store)
		world.producer.Resume()
		synctest.Wait()

		world.expectObeyed(t, id, domain.EndCommand, domain.ReplayEnded)
		close(store.release)
		synctest.Wait()
		world.createUnwatched(t, domain.RealTime)
	})
}

func TestAReplayTheStoreLostFreesItsPlace(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(4)...)
		id := world.create(t, domain.RealTime)
		world.shutdown(t)

		world.produceWith(world.publisher)

		if err := world.roster.Recall(t.Context()); err != nil {
			t.Fatal(err)
		}

		if err := world.store.Discard(t.Context(), id); err != nil {
			t.Fatal(err)
		}

		world.producer.Resume()
		synctest.Wait()

		for range maxActive {
			world.createUnwatched(t, domain.RealTime)
		}
	})
}

func TestADiscardedReplayObeysNothingEvenWhileTheStoreHasIt(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newWorld(t, everySecond(4)...)
		world.store.LoseAnswers()

		if _, err := world.replays().Create(t.Context(), match, domain.RealTime); err == nil {
			t.Fatal("Create() = nil with the answer lost, want an error")
		}

		synctest.Wait()
		world.store.Start()

		if kept := world.store.Len(); kept != 1 {
			t.Fatalf("the store has %d Replays, want the one not discarded yet", kept)
		}

		world.expectRefused(t, firstReplay, domain.ResumeCommand, domain.ReplayNotFoundCode)
	})
}

func TestSimultaneousCommandsAndViewersNeitherLoseNorRepeatAnEvent(t *testing.T) {
	t.Parallel()

	seed := testsupport.Rand(t).Uint64()

	synctest.Test(t, func(t *testing.T) {
		const total = 50

		world := newWorld(t, everySecond(total)...)
		id := world.createUnwatched(t, 10)

		var using sync.WaitGroup

		for user := range uint64(8) {
			using.Go(func() {
				random := rand.New(rand.NewPCG(seed, user))
				obeying := []domain.ReplayCommand{domain.PauseCommand, domain.ResumeCommand, domain.SpeedCommand(5), domain.SpeedCommand(10)}

				for range 40 {
					leave := world.audience.Join(id)

					_, err := world.producer.Command(t.Context(), id, obeying[random.IntN(len(obeying))])
					if err != nil && refusalOf(err) != domain.ReplayNotActiveCode {
						t.Errorf("Command() = %v, want it obeyed or refused by a completed Replay", err)
					}

					_ = world.clock.WaitUntil(t.Context(), world.clock.Now().Add(time.Duration(random.IntN(5))*tick))

					leave()
				}
			})
		}

		world.let(time.Minute)
		using.Wait()
		world.watch(id)

		if _, err := world.producer.Command(t.Context(), id, domain.ResumeCommand); err != nil && refusalOf(err) != domain.ReplayNotActiveCode {
			t.Errorf("Command() = %v", err)
		}

		world.let(2 * time.Minute)
		world.assertPublishedOnce(t, id, total)
		world.assertProgress(t, id, domain.ReplayCompleted, total)
	})
}

func TestACommandAtTheMomentOfTheAbandonmentIsObeyedOrRefused(t *testing.T) {
	t.Parallel()

	for range 20 {
		synctest.Test(t, func(t *testing.T) {
			world := newWorld(t, everySecond(3)...)
			id := world.createUnwatched(t, domain.RealTime)
			world.let(patience - tick)

			answered := make(chan error, 1)

			go func() {
				_, err := world.producer.Command(t.Context(), id, domain.PauseCommand)
				answered <- err
			}()

			world.clock.Advance(tick)

			if err := <-answered; err != nil {
				assertRefusal(t, err, domain.ReplayNotActiveCode)
			}

			synctest.Wait()
			world.assertProgress(t, id, domain.ReplayEnded, 0)
		})
	}
}

func TestAReplayWhoseMatchHasAnotherNumberOfEventsStillFinishes(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		totalEvents, position, published int
		want                             domain.ReplayState
	}{
		"fewer events":            {5, 0, 3, domain.ReplayEnded},
		"fewer than its position": {5, 4, 0, domain.ReplayEnded},
		"more events":             {2, 0, 2, domain.ReplayCompleted},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				world := newWorld(t, everySecond(3)...)
				world.shutdown(t)

				reading, err := world.matches.LatestReading(t.Context(), match)
				if err != nil {
					t.Fatal(err)
				}

				kept := domain.Replay{
					ID: firstReplay, Match: match, State: domain.ReplayPlaying, Speed: 1, Position: tt.position, TotalEvents: tt.totalEvents,
					Reading: reading, ExpiresAt: world.clock.Now().Add(24 * time.Hour),
				}
				if err := world.store.Create(t.Context(), kept); err != nil {
					t.Fatal(err)
				}

				world.watch(kept.ID)
				world.restart(t)
				world.let(time.Minute)

				if published := len(world.publisher.Publications(kept.ID)); published != tt.published {
					t.Errorf("%d events were published, want %d", published, tt.published)
				}

				world.assertProgress(t, kept.ID, tt.want, tt.position+tt.published)

				if tt.want == domain.ReplayEnded {
					world.assertLogged(t, "replay stopped", "fewer events")
				}

				if strings.Contains(world.log.String(), string(kept.ID)) {
					t.Errorf("the log has the id of the Replay:\n%s", world.log)
				}

				world.assertNoneLeftActive(t)
			})
		})
	}
}

var everyCommand = []domain.ReplayCommand{domain.PauseCommand, domain.ResumeCommand, domain.EndCommand, domain.SpeedCommand(2)}

func (w *world) command(t *testing.T, id domain.ReplayID, command domain.ReplayCommand) (domain.Replay, error) {
	t.Helper()

	begun := time.Now()

	replay, err := w.producer.Command(t.Context(), id, command)
	if took := time.Since(begun); took > commandLimit {
		t.Errorf("the command took %v, want at most %v", took, commandLimit)
	}

	return replay, err
}

func (w *world) expectObeyed(t *testing.T, id domain.ReplayID, command domain.ReplayCommand, want domain.ReplayState) domain.Replay {
	t.Helper()

	replay, err := w.command(t, id, command)
	if err != nil {
		t.Fatalf("Command() = %v, want it obeyed", testsupport.WithCause(err))
	}

	if kept, err := w.store.Get(t.Context(), id); err != nil || replay.State != want || !reflect.DeepEqual(kept, replay) {
		t.Errorf("Command() = %+v and the store has %+v, %v, want both %s", replay, kept, err, want)
	}

	return replay
}

func (w *world) expectSpeed(t *testing.T, id domain.ReplayID, speed domain.Speed, state domain.ReplayState) {
	t.Helper()

	if replay := w.expectObeyed(t, id, domain.SpeedCommand(speed), state); replay.Speed != speed {
		t.Errorf("the speed is %d, want %d", replay.Speed, speed)
	}
}

func (w *world) expectRefused(t *testing.T, id domain.ReplayID, command domain.ReplayCommand, want domain.ProblemCode) {
	t.Helper()

	_, err := w.command(t, id, command)
	assertRefusal(t, err, want)
}

func assertRefusal(t *testing.T, err error, want domain.ProblemCode) {
	t.Helper()

	if got := refusalOf(err); got != want {
		t.Errorf("error = %v with the code %q, want %q", err, got, want)
	}
}

func refusalOf(err error) domain.ProblemCode {
	var refused *domain.DomainError
	if errors.As(err, &refused) {
		return refused.Code()
	}

	return ""
}
