// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

func TestAResultAgreesWithTheScoreboardItEndsWith(t *testing.T) {
	t.Parallel()

	regular := domain.MatchResult{RegularTime: domain.Goals{Home: 2, Away: 1}}
	extra := domain.MatchResult{RegularTime: domain.Goals{Home: 1, Away: 1}, ExtraTime: &domain.Goals{Home: 1}}
	penalties := domain.MatchResult{RegularTime: domain.Goals{Home: 1, Away: 1}, ExtraTime: &domain.Goals{Home: 1, Away: 1}, Penalties: &domain.Goals{Home: 4, Away: 3}}

	for name, tt := range map[string]struct {
		result     domain.MatchResult
		scoreboard domain.Scoreboard
		want       bool
	}{
		"regular time":                      {regular, domain.Scoreboard{Goals: domain.Goals{Home: 2, Away: 1}}, true},
		"sides swapped":                     {regular, domain.Scoreboard{Goals: domain.Goals{Home: 1, Away: 2}}, false},
		"a goal short":                      {regular, domain.Scoreboard{Goals: domain.Goals{Home: 1, Away: 1}}, false},
		"extra time added":                  {extra, domain.Scoreboard{Goals: domain.Goals{Home: 2, Away: 1}}, true},
		"extra time left out":               {extra, domain.Scoreboard{Goals: domain.Goals{Home: 1, Away: 1}}, false},
		"shootout apart":                    {penalties, domain.Scoreboard{Goals: domain.Goals{Home: 2, Away: 2}, PenaltyShootout: &domain.Goals{Home: 4, Away: 3}}, true},
		"another shootout":                  {penalties, domain.Scoreboard{Goals: domain.Goals{Home: 2, Away: 2}, PenaltyShootout: &domain.Goals{Home: 3, Away: 4}}, false},
		"goals off, shootout right":         {penalties, domain.Scoreboard{Goals: domain.Goals{Home: 2, Away: 1}, PenaltyShootout: &domain.Goals{Home: 4, Away: 3}}, false},
		"shootout missing":                  {penalties, domain.Scoreboard{Goals: domain.Goals{Home: 2, Away: 2}}, false},
		"a goalless shootout nobody played": {regular, domain.Scoreboard{Goals: domain.Goals{Home: 2, Away: 1}, PenaltyShootout: &domain.Goals{}}, false},
	} {
		if got := tt.result.Agrees(tt.scoreboard); got != tt.want {
			t.Errorf("%s: Agrees() = %v, want %v", name, got, tt.want)
		}
	}
}
