// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

const penaltyShootoutPeriod = 5

// Goals are the goals of each Team of a Match.
type Goals struct {
	Home int
	Away int
}

// Scoreboard is the score of a Match at one of its events. PenaltyShootout is
// apart from Goals, and nil until the shootout starts.
type Scoreboard struct {
	Goals

	PenaltyShootout *Goals
}

// ScoreboardAt returns the Scoreboard at the event of index, from the events of
// one Replay in any order. An event that is there twice counts once. See ADR-0030.
func ScoreboardAt(index int, events []MatchEvent) Scoreboard {
	var (
		scoreboard Scoreboard
		counted    = make(map[int]struct{}, len(events))
	)

	for _, event := range events {
		if _, repeated := counted[event.Index]; repeated || event.Index > index {
			continue
		}

		counted[event.Index] = struct{}{}
		scoreboard.count(event)
	}

	return scoreboard
}

func (s *Scoreboard) count(event MatchEvent) {
	goals := &s.Goals

	if event.Period == penaltyShootoutPeriod {
		if s.PenaltyShootout == nil {
			s.PenaltyShootout = &Goals{}
		}

		goals = s.PenaltyShootout
	}

	switch {
	case !event.isGoal():
	case event.Team == SideHome:
		goals.Home++
	default:
		goals.Away++
	}
}

// ChangesScoreboard tells whether e is one of the events a Scoreboard depends on:
// a goal, or anything of the penalty shootout.
func (e MatchEvent) ChangesScoreboard() bool {
	return e.isGoal() || e.Period == penaltyShootoutPeriod
}

func (e MatchEvent) isGoal() bool {
	return e.Type == EventOwnGoalFor || e.Type == EventShot && e.Shot != nil && e.Shot.Outcome == ShotGoal
}
