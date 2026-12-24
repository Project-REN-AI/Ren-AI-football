// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"fmt"
	"math"
	"reflect"
	"slices"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// MatchEventStoreOnClock is a domain.MatchEventStore whose events expire by Clock,
// and how a test makes Clock reach an instant, and stops and starts what is behind
// the store.
type MatchEventStoreOnClock struct {
	Store     domain.MatchEventStore
	Clock     domain.Clock
	WaitUntil func(t *testing.T, instant time.Time)
	Stop      func(t *testing.T)
	Start     func(t *testing.T)
}

// MatchEventStoreContract runs the behaviour every domain.MatchEventStore keeps
// as subtests of t, one after the other, against the same store. ids gives
// Replays the store never had.
func MatchEventStoreContract(t *testing.T, ids domain.ReplayIDGenerator, on MatchEventStoreOnClock) {
	t.Helper()

	store := func(t *testing.T, lifetime time.Duration, events ...domain.MatchEvent) time.Time {
		t.Helper()

		expiresAt := on.Clock.Now().Add(lifetime)
		for _, event := range events {
			if kept, err := on.Store.Store(t.Context(), event, expiresAt); err != nil || kept != (lifetime > 0) {
				t.Fatalf("Store(event %d) = %v, %v, want %v", event.Index, kept, WithCause(err), lifetime > 0)
			}
		}

		return expiresAt
	}
	expectEvents := func(t *testing.T, replay domain.ReplayID, want ...domain.MatchEvent) {
		t.Helper()

		got, err := on.Store.Events(t.Context(), replay, 1, math.MaxInt32, 100)
		if err != nil || len(got) != len(want) || len(want) > 0 && !reflect.DeepEqual(got, want) {
			t.Errorf("Events() = %+v, %v, want %+v", got, WithCause(err), want)
		}
	}

	t.Run("gives back once each event kept, twice and out of order, by its index", func(t *testing.T) {
		replay, other := ids.NewReplayID(), ids.NewReplayID()
		first, goal, largest := passEvent(replay, 1), goalEvent(replay, 2, 1, domain.SideHome), passEvent(replay, math.MaxInt32)

		store(t, time.Hour, largest, goal, first, goal, passEvent(other, 7), first)
		expectEvents(t, replay, first, goal, largest)
		expectEvents(t, other, passEvent(other, 7))
		expectEvents(t, ids.NewReplayID())
	})

	t.Run("gives the first events of a range, limits included", func(t *testing.T) {
		replay := ids.NewReplayID()
		for index := 1; index <= 9; index++ {
			store(t, time.Hour, passEvent(replay, index))
		}

		for _, tt := range []struct {
			first, last, limit int
			want               []int
		}{
			{3, 6, 100, []int{3, 4, 5, 6}},
			{3, 6, 2, []int{3, 4}},
			{8, 100, 4, []int{8, 9}},
			{4, 4, 1, []int{4}},
			{10, 100, 5, nil},
		} {
			got, err := on.Store.Events(t.Context(), replay, tt.first, tt.last, tt.limit)
			if err != nil || !slices.Equal(indexesOf(got), tt.want) {
				t.Errorf("Events(%d, %d, %d) = %v, %v, want %v", tt.first, tt.last, tt.limit, indexesOf(got), WithCause(err), tt.want)
			}
		}
	})

	t.Run("tells whether it has an event", func(t *testing.T) {
		replay := ids.NewReplayID()
		store(t, time.Hour, passEvent(replay, 2))

		for index, want := range map[int]bool{1: false, 2: true, 3: false} {
			if got, err := on.Store.Contains(t.Context(), replay, index); err != nil || got != want {
				t.Errorf("Contains(%d) = %v, %v, want %v", index, got, WithCause(err), want)
			}
		}
	})

	t.Run("gives the index of each event it has, once and in order", func(t *testing.T) {
		replay, other := ids.NewReplayID(), ids.NewReplayID()
		store(t, time.Hour, passEvent(replay, 7), goalEvent(replay, 2, 1, domain.SideHome), passEvent(replay, 7), passEvent(replay, math.MaxInt32), passEvent(other, 4))

		for of, want := range map[domain.ReplayID][]int{replay: {2, 7, math.MaxInt32}, other: {4}, ids.NewReplayID(): nil} {
			if got, err := on.Store.StoredIndexes(t.Context(), of); err != nil || !slices.Equal(got, want) {
				t.Errorf("StoredIndexes() = %v, %v, want %v", got, WithCause(err), want)
			}
		}
	})

	t.Run("gives the events up to an index that change the Scoreboard", func(t *testing.T) {
		replay := ids.NewReplayID()
		ownGoal := domain.MatchEvent{Replay: replay, Index: 4, TotalEvents: 9, Period: 1, Type: domain.EventOwnGoalFor, Team: domain.SideAway}
		shootout := domain.MatchEvent{Replay: replay, Index: 6, TotalEvents: 9, Period: 5, Type: domain.EventPeriodStart, Team: domain.SideHome}
		goal, kick := goalEvent(replay, 2, 1, domain.SideHome), goalEvent(replay, 7, 5, domain.SideAway)

		store(t, time.Hour, kick, shootout, passEvent(replay, 5), ownGoal, passEvent(replay, 3), goal, passEvent(replay, 1), goal)

		for last, want := range map[int][]domain.MatchEvent{1: nil, 2: {goal}, 5: {goal, ownGoal}, 100: {goal, ownGoal, shootout, kick}} {
			got, err := on.Store.ScoreboardEvents(t.Context(), replay, last)
			if err != nil || len(got) != len(want) || len(want) > 0 && !reflect.DeepEqual(got, want) {
				t.Errorf("ScoreboardEvents(%d) = %+v, %v, want %+v", last, got, WithCause(err), want)
			}
		}
	})

	t.Run("loses the events when they expire and not before, even those kept again", func(t *testing.T) {
		short, long := ids.NewReplayID(), ids.NewReplayID()
		expiresAt := store(t, shortLifetime, passEvent(short, 1))
		store(t, time.Hour, passEvent(long, 1))

		if _, err := on.Store.Store(t.Context(), passEvent(short, 1), expiresAt); err != nil {
			t.Fatalf("Store() = %v", WithCause(err))
		}

		expectEvents(t, short, passEvent(short, 1))
		on.WaitUntil(t, expiresAt)

		Eventually(t, storeTimeout, func(ctx context.Context) error {
			if got, err := on.Store.Events(ctx, short, 1, 1, 1); err != nil || len(got) > 0 {
				return fmt.Errorf("Events() past their end = %+v, %w, want none", got, WithCause(err))
			}

			return nil
		})
		expectEvents(t, long, passEvent(long, 1))
	})

	t.Run("keeps no event of a Replay that already expired", func(t *testing.T) {
		replay := ids.NewReplayID()
		store(t, 0, passEvent(replay, 1))
		store(t, -time.Hour, passEvent(replay, 2))
		expectEvents(t, replay)
	})

	t.Run("is unavailable while the store is out, and keeps once an event it was asked for before and after", func(t *testing.T) {
		replay := ids.NewReplayID()
		event := goalEvent(replay, 1, 1, domain.SideHome)

		on.Stop(t)

		_, err := on.Store.Store(t.Context(), event, on.Clock.Now().Add(time.Hour))
		expectCode(t, err, domain.DependencyUnavailableCode)

		_, err = on.Store.Contains(t.Context(), replay, 1)
		expectCode(t, err, domain.DependencyUnavailableCode)

		_, err = on.Store.StoredIndexes(t.Context(), replay)
		expectCode(t, err, domain.DependencyUnavailableCode)

		_, err = on.Store.Events(t.Context(), replay, 1, 1, 1)
		expectCode(t, err, domain.DependencyUnavailableCode)

		_, err = on.Store.ScoreboardEvents(t.Context(), replay, 1)
		expectCode(t, err, domain.DependencyUnavailableCode)

		on.Start(t)

		if err := onceBack(t, func(ctx context.Context) error {
			_, err := on.Store.Store(ctx, event, on.Clock.Now().Add(time.Hour))

			return err
		}); err != nil {
			t.Fatalf("Store() once the store is back = %v", WithCause(err))
		}

		var kept []domain.MatchEvent

		if err := onceBack(t, func(ctx context.Context) (err error) {
			kept, err = on.Store.Events(ctx, replay, 1, math.MaxInt32, 100)

			return err
		}); err != nil || !reflect.DeepEqual(kept, []domain.MatchEvent{event}) {
			t.Errorf("Events() = %+v, %v, want %+v", kept, WithCause(err), event)
		}
	})
}

func passEvent(replay domain.ReplayID, index int) domain.MatchEvent {
	return domain.MatchEvent{
		Replay: replay, Index: index, TotalEvents: math.MaxInt32, Period: 1, PeriodTime: 1500, Second: 1, Type: domain.EventPass, Team: domain.SideAway,
		Player: &domain.Player{Name: "Iris Inácio"}, Location: &domain.Location{X: 60.5, Y: 40}, EndLocation: &domain.Location{X: 72, Y: 44},
		Pass:        &domain.Pass{Length: 12.5, Angle: -1.25, Height: domain.PassHeightGround},
		FreezeFrame: &domain.FreezeFrame{VisibleArea: []domain.Location{{X: 1, Y: 2}}, Players: []domain.FramedPlayer{{Actor: true, Location: domain.Location{X: 60.5, Y: 40}}}},
	}
}

func goalEvent(replay domain.ReplayID, index, period int, team domain.Side) domain.MatchEvent {
	return domain.MatchEvent{
		Replay: replay, Index: index, TotalEvents: math.MaxInt32, Period: period, Type: domain.EventShot, Team: team,
		Player: &domain.Player{Name: "Jana Jardim"}, Location: &domain.Location{X: 108, Y: 40}, EndLocation: &domain.Location{X: 120, Y: 41},
		Shot: &domain.Shot{Type: domain.ShotTypeOpenPlay, Outcome: domain.ShotGoal, Technique: domain.ShotTechniqueNormal, BodyPart: domain.BodyPartHead},
	}
}

func indexesOf(events []domain.MatchEvent) []int {
	var indexes []int
	for _, event := range events {
		indexes = append(indexes, event.Index)
	}

	return indexes
}
