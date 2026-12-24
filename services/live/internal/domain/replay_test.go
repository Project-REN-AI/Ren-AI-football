// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

func TestOnlyAnActiveReplayChangesItsState(t *testing.T) {
	t.Parallel()

	moves := map[string]struct {
		move func(domain.Replay) domain.Replay
		want domain.Replay
	}{
		"paused":            {domain.Replay.Paused, domain.Replay{State: domain.ReplayPaused, Position: 1, TotalEvents: 3}},
		"resumed":           {domain.Replay.Resumed, domain.Replay{State: domain.ReplayPlaying, Position: 1, TotalEvents: 3}},
		"ended":             {domain.Replay.Ended, domain.Replay{State: domain.ReplayEnded, Position: 1, TotalEvents: 3}},
		"published to last": {func(r domain.Replay) domain.Replay { return r.PublishedNext().PublishedNext() }, domain.Replay{State: domain.ReplayCompleted, Position: 3, TotalEvents: 3}},
	}

	for name, tt := range moves {
		for state, active := range map[domain.ReplayState]bool{
			domain.ReplayPlaying: true, domain.ReplayPaused: true, domain.ReplayCompleted: false, domain.ReplayEnded: false,
		} {
			from := domain.Replay{State: state, Position: 1, TotalEvents: 3}

			want := from
			if active {
				want = tt.want
			}

			if got := tt.move(from); got.State != want.State || got.Position != want.Position {
				t.Errorf("a %s Replay %s is %s at %d, want %s at %d", state, name, got.State, got.Position, want.State, want.Position)
			}

			if state.Active() != active {
				t.Errorf("%s is active = %v, want %v", state, state.Active(), active)
			}
		}
	}
}

func TestAPausePostponesWhatWasLeftOfTheWait(t *testing.T) {
	t.Parallel()

	start := time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC)
	pace := domain.NewPace([]domain.MatchEvent{{Period: 1}, {Period: 1, PeriodTime: 60_000}}, 2, 1, start)

	pace.Postpone(time.Hour)
	pace.Postpone(time.Second)

	if got, want := pace.DueAt(2), start.Add(time.Hour+31*time.Second); !got.Equal(want) {
		t.Errorf("due at %v, want %v", got, want)
	}
}
