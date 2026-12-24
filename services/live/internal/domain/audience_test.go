// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"context"
	"errors"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	watchedReplay domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"
	otherReplay   domain.ReplayID = "8c2d3e4f-5061-4728-93a4-b5c6d7e8f90a"

	patience = 10 * time.Minute
)

type arrival struct {
	came bool
	err  error
	done bool
}

func awaitViewer(ctx context.Context, attendance *domain.Attendance) *arrival {
	got := &arrival{}

	go func() {
		got.came, got.err = attendance.Await(ctx, patience)
		got.done = true
	}()

	synctest.Wait()

	return got
}

func TestAwaitTellsWhenAViewerComes(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
		audience := domain.NewAudience(clock)

		attendance := audience.Watch(watchedReplay)
		defer attendance.Close()

		got := awaitViewer(t.Context(), attendance)
		defer audience.Join(otherReplay)()

		clock.Advance(patience - time.Millisecond)
		synctest.Wait()

		if got.done || attendance.Present() {
			t.Fatal("a viewer of another Replay, or nobody, counts as one of this")
		}

		defer audience.Join(watchedReplay)()
		synctest.Wait()

		if !got.done || !got.came || got.err != nil || !attendance.Present() {
			t.Errorf("Await() = %+v once a viewer came, want true", *got)
		}
	})
}

func TestAwaitCountsItsPatienceFromTheLastViewerThatLeft(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
		audience := domain.NewAudience(clock)
		attendance := audience.Watch(watchedReplay)
		first, second := audience.Join(watchedReplay), audience.Join(watchedReplay)

		clock.Advance(time.Hour)
		first()
		first()

		if !attendance.Present() {
			t.Error("a viewer that left twice took another one with it")
		}

		clock.Advance(time.Hour)
		second()

		got := awaitViewer(t.Context(), attendance)

		clock.Advance(patience - time.Millisecond)
		synctest.Wait()

		if got.done {
			t.Fatalf("Await() = %+v before its patience ended", *got)
		}

		clock.Advance(time.Millisecond)
		synctest.Wait()

		if !got.done || got.came || got.err != nil {
			t.Errorf("Await() = %+v at the end of its patience, want false", *got)
		}

		attendance.Close()

		again := audience.Watch(watchedReplay)
		defer again.Close()

		if got := awaitViewer(t.Context(), again); got.done {
			t.Errorf("Await() = %+v at once for a Replay watched anew, want it to wait", *got)
		}

		clock.Advance(patience)
	})
}

func TestAwaitEndsWithItsContext(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		audience := domain.NewAudience(testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC)))

		attendance := audience.Watch(watchedReplay)
		defer attendance.Close()

		ctx, cancel := context.WithCancel(t.Context())
		got := awaitViewer(ctx, attendance)

		cancel()
		synctest.Wait()

		if !got.done || !errors.Is(got.err, context.Canceled) {
			t.Errorf("Await() = %+v with its context done, want %v", *got, context.Canceled)
		}
	})
}

func TestWhileLastsUntilTheLastViewerLeaves(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		audience := domain.NewAudience(testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC)))

		attendance := audience.Watch(watchedReplay)
		defer attendance.Close()

		empty, release := attendance.While(t.Context())
		defer release()

		if empty.Err() == nil {
			t.Error("While() lasts without viewers")
		}

		first, second := audience.Join(watchedReplay), audience.Join(watchedReplay)

		watched, release := attendance.While(t.Context())
		defer release()

		first()
		synctest.Wait()

		if watched.Err() != nil {
			t.Error("While() ended with a viewer left")
		}

		second()
		synctest.Wait()

		if watched.Err() == nil {
			t.Error("While() goes on after the last viewer left")
		}
	})
}
