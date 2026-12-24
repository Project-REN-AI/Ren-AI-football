// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"reflect"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestScoreboardCountsTheGoalsUpToAnEvent(t *testing.T) {
	t.Parallel()

	events := []domain.MatchEvent{
		{Index: 1, Period: 1, Type: domain.EventPeriodStart, Team: domain.SideHome},
		shot(2, 1, domain.SideHome, domain.ShotGoal),
		shot(3, 1, domain.SideAway, domain.ShotSaved),
		{Index: 4, Period: 2, Type: domain.EventOwnGoalAgainst, Team: domain.SideHome},
		{Index: 5, Period: 2, Type: domain.EventOwnGoalFor, Team: domain.SideAway},
		{Index: 6, Period: 2, Type: domain.EventGoalkeeper, Team: domain.SideHome, Goalkeeper: &domain.Goalkeeper{Action: domain.GoalkeeperGoalConceded}},
		shot(7, 4, domain.SideAway, domain.ShotGoal),
		{Index: 8, Period: 5, Type: domain.EventPeriodStart, Team: domain.SideHome},
		shot(9, 5, domain.SideHome, domain.ShotGoal),
		shot(10, 5, domain.SideAway, domain.ShotPost),
		shot(11, 5, domain.SideAway, domain.ShotGoal),
		shot(12, 5, domain.SideHome, domain.ShotGoal),
	}

	for index, want := range map[int]domain.Scoreboard{
		1:   {},
		2:   {Goals: domain.Goals{Home: 1}},
		4:   {Goals: domain.Goals{Home: 1}},
		6:   {Goals: domain.Goals{Home: 1, Away: 1}},
		7:   {Goals: domain.Goals{Home: 1, Away: 2}},
		8:   {Goals: domain.Goals{Home: 1, Away: 2}, PenaltyShootout: &domain.Goals{}},
		10:  {Goals: domain.Goals{Home: 1, Away: 2}, PenaltyShootout: &domain.Goals{Home: 1}},
		100: {Goals: domain.Goals{Home: 1, Away: 2}, PenaltyShootout: &domain.Goals{Home: 2, Away: 1}},
	} {
		if got := domain.ScoreboardAt(index, events); !reflect.DeepEqual(got, want) {
			t.Errorf("ScoreboardAt(%d) = %+v and %+v, want %+v and %+v", index, got.Goals, got.PenaltyShootout, want.Goals, want.PenaltyShootout)
		}
	}
}

func TestAnyOrderOfArrivalWithRepetitionGivesTheSameScoreboard(t *testing.T) {
	t.Parallel()

	random := testsupport.Rand(t)

	for range 500 {
		events, want := randomMatch(random.IntN)
		index := random.IntN(len(events) + 2)

		arrived := append([]domain.MatchEvent(nil), events...)
		for range random.IntN(2 * len(events)) {
			arrived = append(arrived, events[random.IntN(len(events))])
		}

		random.Shuffle(len(arrived), func(i, j int) { arrived[i], arrived[j] = arrived[j], arrived[i] })

		if got := domain.ScoreboardAt(index, arrived); !reflect.DeepEqual(got, want[min(index, len(events))]) {
			t.Fatalf("ScoreboardAt(%d) of %+v = %+v, want %+v", index, arrived, got, want[min(index, len(events))])
		}
	}
}

func randomMatch(intN func(int) int) ([]domain.MatchEvent, []domain.Scoreboard) {
	var (
		sides       = []domain.Side{domain.SideHome, domain.SideAway}
		events      []domain.MatchEvent
		scoreboards = make([]domain.Scoreboard, 1)
		period      = 1
	)

	for index := 1; index <= 1+intN(40); index++ {
		period = min(5, period+intN(8)/7)
		side, next := sides[intN(2)], scoreboards[index-1]

		if period == 5 {
			shootout := domain.Goals{}
			if next.PenaltyShootout != nil {
				shootout = *next.PenaltyShootout
			}

			next.PenaltyShootout = &shootout
		}

		event := domain.MatchEvent{Index: index, Period: period, Type: domain.EventPass, Team: side}

		switch intN(4) {
		case 0:
			event = shot(index, period, side, domain.ShotGoal)
			goals := &next.Goals

			if period == 5 {
				goals = next.PenaltyShootout
			}

			if side == domain.SideHome {
				goals.Home++
			} else {
				goals.Away++
			}
		case 1:
			event = shot(index, period, side, domain.ShotWayward)
		}

		events, scoreboards = append(events, event), append(scoreboards, next)
	}

	return events, scoreboards
}

func shot(index, period int, team domain.Side, outcome domain.ShotOutcome) domain.MatchEvent {
	return domain.MatchEvent{Index: index, Period: period, Type: domain.EventShot, Team: team, Shot: &domain.Shot{Outcome: outcome}}
}
