// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"fmt"
	"slices"
	"strings"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const aMoment = time.Millisecond

func TestAnEventRetainedForFiveSecondsIsAGapUntilItIsStored(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id, viewer := stage.playRetaining(t, 2)

		stage.let(gapDelay - aMoment)
		viewer.expectGaps(t)
		stage.expectMissing(t, id, 0)

		stage.let(aMoment)
		viewer.expectGaps(t, "GAP 1")
		stage.expectMissing(t, id, 1)

		stage.events.Start()
		stage.let(10 * time.Second)
		viewer.expectGaps(t, "GAP 1", "GAP 0")
		viewer.expectInOrder(t, "GAP 1", "EVENT 2 0-1", "GAP 0")
		stage.expectMissing(t, id, 0)
	})
}

func TestTheGapGoesDownAsEachRetainedEventIsStoredInAnyOrder(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id, viewer := stage.playRetaining(t, 4)

		stage.let(gapDelay)
		viewer.expectGaps(t, "GAP 3")

		stage.events.Start()

		for _, index := range []int{4, 2, 2, 3} {
			stage.publish(t, periodEnd(id, index))
			synctest.Wait()
		}

		viewer.expectGaps(t, "GAP 3", "GAP 2", "GAP 1", "GAP 0")
		viewer.expectInOrder(t, "EVENT 4 0-0", "GAP 2", "EVENT 2 0-0", "GAP 1", "EVENT 3 0-0", "GAP 0")
	})
}

func TestTheGapDoesNotBlinkWhileAnEventComesBackFromTheDeadLetters(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		_, viewer := stage.playRetaining(t, 2)

		stage.awaitDeadLetters(t, 1)
		stage.expectReprocessing(t, "", `{"republished":1,"alreadyStored":0,"expired":0,"unreadable":0}`)
		stage.awaitDeadLetters(t, 2)
		viewer.expectGaps(t, "GAP 1")

		stage.events.Start()
		stage.expectReprocessing(t, "", `{"republished":1,"alreadyStored":0,"expired":0,"unreadable":0}`)
		synctest.Wait()
		viewer.expectGaps(t, "GAP 1", "GAP 0")
		viewer.expectInOrder(t, "EVENT 2 0-1", "GAP 0")
	})
}

func TestAnEventStoredWithoutAnAnswerReachesItsViewersAndIsNoGap(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id := stage.create(t, atSecond(0), scored(1, domain.SideAway))
		viewer := watch(t, stage.server, id, "")
		stage.let(0)
		stage.events.LoseAnswers()
		stage.let(time.Second)

		if received := viewer.received(); slices.Contains(received, "EVENT 2 0-1") {
			t.Fatalf("received %q, want nobody told of the event 2 yet", received)
		}

		stage.let(gapDelay)
		viewer.expect(t, "EVENT 2 0-1")
		stage.expectMissing(t, id, 0)

		if missing := viewer.lastMissing(); missing != 0 {
			t.Errorf("the viewer was last told of %d missing events, want none", missing)
		}
	})
}

func TestACheckThatWaitsForTheCatalogDoesNotHoldTheGap(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.results.Stop(t)

		id := stage.completeRetaining(t, 1)
		viewer := watch(t, stage.server, id, "")
		stage.let(checkDelay)
		viewer.expectGaps(t, "GAP 1")

		stage.events.Start()
		stage.events.LoseAnswers()
		stage.let(10 * time.Second)
		stage.let(10 * time.Second)
		viewer.expectInOrder(t, "GAP 1", "EVENT 2 0-1", "GAP 0")
	})
}

func TestAStoreThatIsOutFromTheStartOfTheReplayDoesNotHideTheGap(t *testing.T) {
	t.Parallel()

	refuse := func(s *stage) { s.events.FailWith(domain.DependencyUnavailable(errNotAsked)) }

	for name, tt := range map[string]struct{ out, back func(*stage) }{
		"nothing was stored":        {refuse, func(s *stage) { s.events.Start() }},
		"it was stored in the dark": {func(s *stage) { s.events.LoseAnswers() }, func(*stage) {}},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				stage := newStage(t)
				stage.events.hidesIndexes.Store(true)
				tt.out(stage)

				id := stage.create(t, scored(0, domain.SideHome))
				viewer := watch(t, stage.server, id, "")
				stage.let(gapDelay - aMoment)
				viewer.expectGaps(t)
				stage.let(aMoment)
				viewer.expectGaps(t, "GAP 1")

				stage.events.hidesIndexes.Store(false)
				tt.back(stage)
				stage.let(time.Minute)
				viewer.expectGaps(t, "GAP 1", "GAP 0")
				viewer.expectInOrder(t, "GAP 1", "EVENT 1 1-0", "GAP 0")
			})
		})
	}
}

func TestAnEventFoundTooSoonToBeAGapStillReachesItsViewers(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.events.hidesIndexes.Store(true)

		id := stage.create(t, atSecond(0), scored(1, domain.SideHome))
		viewer := watch(t, stage.server, id, "")
		stage.let(0)
		viewer.expect(t, "EVENT 1 0-0")
		stage.events.LoseAnswers()
		stage.let(time.Second)

		stage.events.hidesIndexes.Store(false)
		stage.let(gapDelay - time.Second)
		stage.let(time.Second)
		viewer.expect(t, "EVENT 2 1-0")
		stage.expectMissing(t, id, 0)
	})
}

func TestARestartCountsTheGapAgainFromItself(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id, before := stage.playRetaining(t, 3)

		stage.let(gapDelay)
		before.expectGaps(t, "GAP 2")
		stage.restart(t)

		viewer := watch(t, stage.server, id, "")
		stage.let(gapDelay - aMoment)
		viewer.expectGaps(t)
		stage.let(aMoment)
		viewer.expectGaps(t, "GAP 2")

		stage.events.Start()
		stage.let(10 * time.Second)
		viewer.expectInOrder(t, "EVENT 3 0-2", "GAP 0")
		stage.expectMissing(t, id, 0)
	})
}

func TestAViewerThatReadsLateGetsEachEventBeforeTheNumberThatNoLongerCountsIt(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id := stage.create(t, atSecond(0), scored(1, domain.SideAway), scored(3, domain.SideAway), atSecond(3600))
		watch(t, stage.server, id, "")
		stage.let(0)
		stage.events.FailWith(domain.DependencyUnavailable(errNotAsked))

		for _, elapse := range []time.Duration{time.Second, 2 * time.Second, 3 * time.Second} {
			stage.let(elapse)
		}

		late := dial(t, stage.server, id, "?after=1")
		if err := late.readOne(t); err != nil || late.missingInSnapshot(t) != 1 {
			t.Fatalf("read %v, %v, want a snapshot with 1 missing event", late.received(), err)
		}

		stage.events.Start()
		stage.publish(t, periodEnd(id, 4))
		stage.events.FailWith(domain.DependencyUnavailable(errNotAsked))
		stage.let(2 * time.Second)
		stage.events.Start()
		stage.let(10 * time.Second)

		late.read(t)
		synctest.Wait()
		late.expectGaps(t, "GAP 0")
		late.expectInOrder(t, "EVENT 4 0-0", "EVENT 2 0-1", "GAP 0")
		late.expectInOrder(t, "EVENT 4 0-0", "EVENT 3 0-2", "GAP 0")
	})
}

const gapDelay = 5 * time.Second

func (s *stage) let(elapse time.Duration) {
	synctest.Wait()
	s.clock.Advance(elapse)
	synctest.Wait()
}

func (s *stage) playRetaining(t *testing.T, last int) (domain.ReplayID, *viewer) {
	t.Helper()

	times := []testsupport.EventTime{atSecond(0)}
	for range last - 1 {
		times = append(times, scored(1, domain.SideAway))
	}

	id := s.create(t, append(times, atSecond(3600))...)
	viewer := watch(t, s.server, id, "")
	s.let(0)
	s.events.FailWith(domain.DependencyUnavailable(errNotAsked))
	s.let(time.Second)
	viewer.expect(t, "EVENT 1 0-0")

	return id, viewer
}

func (s *stage) expectMissing(t *testing.T, id domain.ReplayID, want int) {
	t.Helper()

	viewer := watch(t, s.server, id, "")
	synctest.Wait()

	if got := viewer.missingInSnapshot(t); got != want {
		t.Errorf("the snapshot says %d events are missing, want %d", got, want)
	}

	viewer.leave(t)
}

func atSecond(second int) testsupport.EventTime {
	return testsupport.EventTime{Period: 1, Time: domain.PeriodTime(1000 * second)}
}

func scored(second int, by domain.Side) testsupport.EventTime {
	at := atSecond(second)
	at.Goal = by

	return at
}

func (v *viewer) missingInSnapshot(t *testing.T) int {
	t.Helper()

	v.mu.Lock()
	defer v.mu.Unlock()

	if len(v.messages) == 0 || v.messages[0].Type != "SNAPSHOT" {
		t.Fatalf("received %v, want a snapshot first", v.messages)
	}

	return v.messages[0].MissingEvents
}

func (v *viewer) lastMissing() int {
	v.mu.Lock()
	defer v.mu.Unlock()

	last := 0

	for _, message := range v.messages {
		if message.Type == "SNAPSHOT" || message.Type == "GAP" {
			last = message.MissingEvents
		}
	}

	return last
}

func (v *viewer) expectGaps(t *testing.T, changes ...string) {
	t.Helper()

	want := append([]string{fmt.Sprintf("GAP %d", v.missingInSnapshot(t))}, changes...)

	got := slices.DeleteFunc(v.received(), func(message string) bool { return !strings.HasPrefix(message, "GAP") })
	if !slices.Equal(got, want) {
		t.Errorf("received the gaps %q, want that of the snapshot again and then each change: %q", got, want)
	}
}

func (v *viewer) expectInOrder(t *testing.T, want ...string) {
	t.Helper()

	received, position := v.received(), 0

	for _, message := range want {
		found := slices.Index(received[position:], message)
		if found < 0 {
			t.Fatalf("received %q, want %q in this order", received, want)
		}

		position += found + 1
	}
}
