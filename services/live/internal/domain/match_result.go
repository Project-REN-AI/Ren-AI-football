// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"time"
)

// CheckAfter is how long after a Replay completed its Scoreboard is compared with
// the MatchResult even if events are still missing, unless the service is set up
// otherwise.
const CheckAfter = 90 * time.Second

// MatchResult is the final result of a Match as the catalog has it. ExtraTime are
// the goals of the extra time alone, and Penalties those of the shootout. Each is
// nil when the Match had none.
type MatchResult struct {
	RegularTime Goals
	ExtraTime   *Goals
	Penalties   *Goals
}

func (r MatchResult) Scoreboard() Scoreboard {
	final := Scoreboard{Goals: r.RegularTime, PenaltyShootout: r.Penalties}
	if r.ExtraTime != nil {
		final.Home += r.ExtraTime.Home
		final.Away += r.ExtraTime.Away
	}

	return final
}

// Agrees tells whether scoreboard is the one a Match with the result ends with: a
// shootout without goals is not the same as none.
func (r MatchResult) Agrees(scoreboard Scoreboard) bool {
	final := r.Scoreboard()
	if final.PenaltyShootout == nil || scoreboard.PenaltyShootout == nil {
		return final == scoreboard
	}

	return final.Goals == scoreboard.Goals && *final.PenaltyShootout == *scoreboard.PenaltyShootout
}

// MatchResultSource is the port that gives the MatchResult of a Match of the
// catalog. It fails with a DomainError of DependencyUnavailableCode when the
// catalog does not answer.
type MatchResultSource interface {
	// Result returns the MatchResult of match, and false if the catalog has none: it
	// does not know the Match, or the Match did not finish.
	Result(ctx context.Context, match MatchID) (MatchResult, bool, error)
}
