// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"context"
	"errors"
	"reflect"
	"strconv"
	"strings"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	aliveReplay   domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"
	expiredReplay domain.ReplayID = "9d3e4f50-6172-4839-84b5-c6d7e8f90a1b"
	unknownReplay domain.ReplayID = "ae4f5061-7283-494a-95c6-d7e8f90a1b2c"
)

var errUnexpected = errors.New("nobody expects this")

func TestReprocessCountsWhatBecameOfEachDeadLetterAndRepublishesOnlyWhatIsMissing(t *testing.T) {
	t.Parallel()

	world := newDeadLettersWorld(t)
	world.store(t, aliveReplay, 2)
	world.fail(t, world.message(aliveReplay, "1"), world.message(aliveReplay, "2"), world.message(expiredReplay, "1"), world.message(unknownReplay, "1"),
		world.message(otherReplay, "1"), world.message("", ""))

	world.expect(t, domain.Reprocessing{Republished: 2, AlreadyStored: 1, Expired: 2, Unreadable: 1})
	world.expectRepublished(t, world.message(aliveReplay, "1"), world.message(otherReplay, "1"))
}

func TestReprocessConsidersEachEventOnceHoweverManyCopiesThereAre(t *testing.T) {
	t.Parallel()

	world := newDeadLettersWorld(t)
	world.store(t, aliveReplay, 2)

	random := testsupport.Rand(t)
	kept := []domain.MatchEventMessage{
		world.message(aliveReplay, "1"), world.message(aliveReplay, "1"), world.message(aliveReplay, "2"), world.message(aliveReplay, "2"),
		world.message(expiredReplay, "1"), world.message(expiredReplay, "1"), world.message(otherReplay, "1"), world.message(otherReplay, "2"),
	}
	random.Shuffle(len(kept), func(i, j int) { kept[i], kept[j] = kept[j], kept[i] })
	world.fail(t, kept...)

	world.expect(t, domain.Reprocessing{Republished: 3, AlreadyStored: 1, Expired: 1})
}

func TestReprocessCountsEachMessageThatDoesNotTellItsEvent(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		key, index string
		readable   bool
	}{
		"no key":                         {"", "1", false},
		"a key in upper case":            {strings.ToUpper(string(aliveReplay)), "1", false},
		"a key that is not UTF-8":        {"\xff\xfe", "1", false},
		"no index":                       {string(aliveReplay), "", false},
		"an index in words":              {string(aliveReplay), "one", false},
		"the index zero":                 {string(aliveReplay), "0", false},
		"a negative index":               {string(aliveReplay), "-1", false},
		"a signed index":                 {string(aliveReplay), "+1", false},
		"an index with a fraction":       {string(aliveReplay), "1.0", false},
		"an index that is not UTF-8":     {string(aliveReplay), "\xff", false},
		"an index past the largest one":  {string(aliveReplay), "2147483648", false},
		"an index past 64 bits":          {string(aliveReplay), "18446744073709551617", false},
		"the largest index":              {string(aliveReplay), strconv.Itoa(domain.MaxIndex), true},
		"the value of no MatchEvent yet": {string(aliveReplay), "1", true},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			world := newDeadLettersWorld(t)
			message := domain.MatchEventMessage{Key: tt.key, Index: tt.index, Value: []byte("{\xff")}
			world.fail(t, message, message)

			if tt.readable {
				world.expect(t, domain.Reprocessing{Republished: 1})
				world.expectRepublished(t, message)

				return
			}

			world.expect(t, domain.Reprocessing{Unreadable: 2})
			world.expectRepublished(t)
		})
	}
}

func TestReprocessReplayLeavesTheOtherReplaysAlone(t *testing.T) {
	t.Parallel()

	world := newDeadLettersWorld(t)
	world.store(t, aliveReplay, 2)
	world.fail(t, world.message(otherReplay, "1"), world.message(aliveReplay, "1"), world.message(aliveReplay, "2"), world.message(aliveReplay, "one"),
		world.message(expiredReplay, "1"), world.message(otherReplay, "one"), world.message("", "1"))

	got, err := world.letters.ReprocessReplay(t.Context(), aliveReplay)
	if want := (domain.Reprocessing{Republished: 1, AlreadyStored: 1, Unreadable: 1}); err != nil || got != want {
		t.Errorf("ReprocessReplay() = %+v, %v, want %+v", got, err, want)
	}

	world.expectRepublished(t, world.message(aliveReplay, "1"))

	got, err = world.letters.ReprocessReplay(t.Context(), expiredReplay)
	if want := (domain.Reprocessing{Expired: 1}); err != nil || got != want {
		t.Errorf("ReprocessReplay() of an expired one = %+v, %v, want %+v", got, err, want)
	}
}

func TestReprocessAgainRepublishesOnlyWhatWasNotStoredSince(t *testing.T) {
	t.Parallel()

	world := newDeadLettersWorld(t)
	world.fail(t, world.message(aliveReplay, "1"), world.message(aliveReplay, "2"))

	world.expect(t, domain.Reprocessing{Republished: 2})
	world.store(t, aliveReplay, 1)
	world.expect(t, domain.Reprocessing{Republished: 1, AlreadyStored: 1})
	world.store(t, aliveReplay, 2)
	world.expect(t, domain.Reprocessing{AlreadyStored: 2})
}

func TestAReplayThatExpiresDuringTheReprocessingGetsNoMoreEvents(t *testing.T) {
	t.Parallel()

	world := newDeadLettersWorld(t)
	world.fail(t, world.message(aliveReplay, "1"), world.message(aliveReplay, "2"))
	world.queue.before(2, func() { world.clock.Advance(time.Hour) })

	world.expect(t, domain.Reprocessing{Republished: 1, Expired: 1})
}

func TestReprocessTellsWhatItDidWhenADependencyFailsMidway(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		stop        func(*deadLettersWorld)
		republished int
	}{
		"the queue":                {func(w *deadLettersWorld) { w.queue.Stop() }, 2},
		"the publisher":            {func(w *deadLettersWorld) { w.publisher.Stop() }, 1},
		"the store of the Replays": {func(w *deadLettersWorld) { w.replays.Stop() }, 2},
		"the store of the events":  {func(w *deadLettersWorld) { w.events.Stop() }, 1},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			world := newDeadLettersWorld(t)
			world.store(t, aliveReplay, 2)
			world.fail(t, world.message(aliveReplay, "1"), world.message(aliveReplay, "2"), world.message(expiredReplay, "1"), world.message(aliveReplay, "one"),
				world.message(aliveReplay, "3"), world.message(otherReplay, "1"), world.message(otherReplay, "2"))
			world.queue.before(5, func() { tt.stop(world) })

			got, err := world.letters.Reprocess(t.Context())

			want := domain.Reprocessing{Republished: tt.republished, AlreadyStored: 1, Expired: 1, Unreadable: 1}

			refused, unavailable := errors.AsType[*domain.DomainError](err)
			if !unavailable || refused.Code() != domain.DependencyUnavailableCode || got != want {
				t.Fatalf("Reprocess() = %+v, %v, want %+v and %s", got, err, want, domain.DependencyUnavailableCode)
			}

			if told := strconv.Itoa(want.Republished) + " republished, 1 already stored, 1 expired and 1 unreadable"; !strings.Contains(refused.Error(), told) {
				t.Errorf("detail = %q, want it to tell %q", refused.Error(), told)
			}

			if cause := errors.Unwrap(err); cause == nil || !strings.Contains(cause.Error(), "the dependency is out") {
				t.Errorf("cause = %v, want the one of the dependency", cause)
			}

			for _, replay := range []domain.ReplayID{aliveReplay, otherReplay, expiredReplay} {
				if strings.Contains(testsupport.WithCause(err).Error(), string(replay)) {
					t.Errorf("%v tells the id of a Replay", testsupport.WithCause(err))
				}
			}

			world.start()
			world.expect(t, domain.Reprocessing{Republished: 4, AlreadyStored: 1, Expired: 1, Unreadable: 1})
		})
	}
}

func TestReprocessGivesUpOnADependencyThatDoesNotAnswerForAMessage(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		world := newDeadLettersWorld(t)
		world.fail(t, world.message(aliveReplay, "1"))

		letters := domain.NewDeadLetters(world.queue, silentPublisher{world.publisher}, world.replays, world.events, world.clock)

		ctx, cancel := context.WithTimeout(t.Context(), 11*time.Second)
		defer cancel()

		got, err := letters.Reprocess(ctx)

		refused, unavailable := errors.AsType[*domain.DomainError](err)
		if !unavailable || refused.Code() != domain.DependencyUnavailableCode || got != (domain.Reprocessing{}) || ctx.Err() != nil {
			t.Errorf("Reprocess() = %+v, %v, want none and %s before 11 s", got, err, domain.DependencyUnavailableCode)
		}
	})
}

func TestReprocessReturnsAnUnexpectedErrorAsItIs(t *testing.T) {
	t.Parallel()

	world := newDeadLettersWorld(t)
	world.fail(t, world.message(aliveReplay, "1"), world.message(aliveReplay, "2"))
	world.queue.failure = errUnexpected

	got, err := world.letters.Reprocess(t.Context())
	if want := (domain.Reprocessing{Republished: 2}); !errors.Is(err, errUnexpected) || got != want {
		t.Errorf("Reprocess() = %+v, %v, want %+v, %v", got, err, want, errUnexpected)
	}
}

func TestOnlyOneReprocessingRunsAtATime(t *testing.T) {
	t.Parallel()

	world := newDeadLettersWorld(t)
	world.fail(t, world.message(aliveReplay, "1"))
	world.queue.before(1, func() {
		for name, reprocess := range map[string]func() (domain.Reprocessing, error){
			"Reprocess":       func() (domain.Reprocessing, error) { return world.letters.Reprocess(t.Context()) },
			"ReprocessReplay": func() (domain.Reprocessing, error) { return world.letters.ReprocessReplay(t.Context(), otherReplay) },
		} {
			got, err := reprocess()
			if refused, ok := errors.AsType[*domain.DomainError](err); !ok || refused.Code() != domain.ReprocessingInProgressCode || got != (domain.Reprocessing{}) {
				t.Errorf("%s() during another = %+v, %v, want %s", name, got, err, domain.ReprocessingInProgressCode)
			}
		}
	})

	world.expect(t, domain.Reprocessing{Republished: 1})
	world.expect(t, domain.Reprocessing{Republished: 1})
}

func TestAReprocessingThatWasInterruptedLetsTheNextOneRun(t *testing.T) {
	t.Parallel()

	t.Run("canceled", func(t *testing.T) {
		t.Parallel()

		world := newDeadLettersWorld(t)
		world.fail(t, world.message(aliveReplay, "1"))

		ctx, cancel := context.WithCancel(t.Context())
		world.queue.before(1, cancel)

		if got, err := world.letters.Reprocess(ctx); !errors.Is(err, context.Canceled) || got != (domain.Reprocessing{}) {
			t.Errorf("Reprocess() = %+v, %v, want none because of %v", got, err, context.Canceled)
		}

		world.expect(t, domain.Reprocessing{Republished: 1})
	})

	t.Run("by a panic", func(t *testing.T) {
		t.Parallel()

		world := newDeadLettersWorld(t)
		world.fail(t, world.message(aliveReplay, "1"))
		world.queue.before(1, func() { panic(errUnexpected) })

		func() {
			defer func() {
				if recovered := recover(); recovered != errUnexpected {
					t.Errorf("recovered %v, want %v", recovered, errUnexpected)
				}
			}()

			_, _ = world.letters.Reprocess(t.Context())
		}()

		world.expect(t, domain.Reprocessing{Republished: 1})
	})
}

type watchedQueue struct {
	*testsupport.FakeDeadLetterQueue

	position int
	hook     func()
	failure  error
}

func (q *watchedQueue) before(position int, hook func()) { q.position, q.hook = position, hook }

func (q *watchedQueue) Read(ctx context.Context, each func(ctx context.Context, failed domain.FailedMatchEvent) error) error {
	position := 0

	if err := q.FakeDeadLetterQueue.Read(ctx, func(ctx context.Context, failed domain.FailedMatchEvent) error {
		position++

		if hook := q.hook; hook != nil && position == q.position {
			q.hook = nil

			hook()
		}

		return each(ctx, failed)
	}); err != nil {
		return err
	}

	return q.failure
}

type silentPublisher struct {
	*testsupport.FakeMatchEventPublisher
}

func (silentPublisher) Republish(ctx context.Context, _ domain.MatchEventMessage) error {
	<-ctx.Done()

	return domain.DependencyUnavailable(ctx.Err())
}

type deadLettersWorld struct {
	clock     *testsupport.FakeClock
	queue     *watchedQueue
	publisher *testsupport.FakeMatchEventPublisher
	replays   *testsupport.FakeReplayStore
	events    *testsupport.FakeMatchEventStore
	letters   *domain.DeadLetters
	expiresAt time.Time
}

func newDeadLettersWorld(t *testing.T) *deadLettersWorld {
	t.Helper()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	world := &deadLettersWorld{
		clock:     clock,
		queue:     &watchedQueue{FakeDeadLetterQueue: testsupport.NewFakeDeadLetterQueue()},
		publisher: testsupport.NewFakeMatchEventPublisher(clock),
		replays:   testsupport.NewFakeReplayStore(clock),
		events:    testsupport.NewFakeMatchEventStore(clock),
		expiresAt: clock.Now().Add(time.Hour),
	}
	world.letters = domain.NewDeadLetters(world.queue, world.publisher, world.replays, world.events, clock)

	for replay, expiresAt := range map[domain.ReplayID]time.Time{aliveReplay: world.expiresAt, otherReplay: world.expiresAt, expiredReplay: clock.Now()} {
		if err := world.replays.Create(t.Context(), domain.Replay{ID: replay, ExpiresAt: expiresAt}); err != nil {
			t.Fatal(err)
		}
	}

	return world
}

func (w *deadLettersWorld) start() {
	w.queue.Start()
	w.publisher.Start()
	w.replays.Start()
	w.events.Start()
}

func (w *deadLettersWorld) message(replay domain.ReplayID, index string) domain.MatchEventMessage {
	return domain.MatchEventMessage{Key: string(replay), Index: index, Value: []byte("of " + index)}
}

func (w *deadLettersWorld) fail(t *testing.T, messages ...domain.MatchEventMessage) {
	t.Helper()

	for _, message := range messages {
		message.PublishedAt = w.clock.Now().Add(-time.Hour)

		if err := w.queue.Send(t.Context(), domain.NewFailedMatchEvent(message, domain.LastRetry, domain.CauseDependencyUnavailable, w.clock.Now())); err != nil {
			t.Fatal(err)
		}
	}
}

func (w *deadLettersWorld) store(t *testing.T, replay domain.ReplayID, index int) {
	t.Helper()

	if _, err := w.events.Store(t.Context(), domain.MatchEvent{Replay: replay, Index: index}, w.expiresAt); err != nil {
		t.Fatal(err)
	}
}

func (w *deadLettersWorld) expect(t *testing.T, want domain.Reprocessing) {
	t.Helper()

	if got, err := w.letters.Reprocess(t.Context()); err != nil || got != want {
		t.Errorf("Reprocess() = %+v, %v, want %+v", got, err, want)
	}
}

func (w *deadLettersWorld) expectRepublished(t *testing.T, want ...domain.MatchEventMessage) {
	t.Helper()

	for position := range want {
		want[position].PublishedAt = w.clock.Now()
	}

	if got := w.publisher.Messages(); len(got)+len(want) > 0 && !reflect.DeepEqual(got, want) {
		t.Errorf("republished %+v, want %+v", got, want)
	}
}
