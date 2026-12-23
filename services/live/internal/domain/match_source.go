// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "context"

// MatchNotReplayableCode is the ProblemCode of a Match that has no Match Link
// in force, no ingested events, or events that do not translate.
const MatchNotReplayableCode ProblemCode = "live.match-not-replayable"

// MatchNotReplayable returns the DomainError of a Match that cannot be
// replayed because of reason, a sentence.
func MatchNotReplayable(reason string) *DomainError {
	return NewDomainError(MatchNotReplayableCode, reason)
}

// RawRecordVersion is one version of a Raw Record, whose content never changes.
type RawRecordVersion struct {
	RawRecord string
	Version   int64
}

// MatchVersions are the versions of the Raw Records of one Match that a Replay
// reads. FreezeFrames is nil when the Match has none.
type MatchVersions struct {
	Events       RawRecordVersion
	FreezeFrames *RawRecordVersion
}

// MatchReferences are the ids the Data Provider gives the Teams of a Match, and
// the ids the catalog gives its Players, by those of the Data Provider.
type MatchReferences struct {
	HomeTeam string
	AwayTeam string
	Players  map[string]PlayerID
}

// MatchReading is all that the events of a Match depend on. A Replay keeps it,
// so that neither a new version nor a new Match Link changes its events.
type MatchReading struct {
	Versions   MatchVersions
	References MatchReferences
}

// MatchSource is the port that gives the Match Events of a Match of the
// catalog. Each method fails with a DomainError: MatchNotReplayableCode when
// the Match cannot be replayed, DependencyUnavailableCode when what holds the
// Match does not answer.
type MatchSource interface {
	// LatestReading returns what to replay match from now.
	LatestReading(ctx context.Context, match MatchID) (MatchReading, error)
	// MatchEvents returns the events of reading, in the order of their index,
	// as events of replay. The same reading always gives the same events. See
	// ADR-0030.
	MatchEvents(ctx context.Context, replay ReplayID, reading MatchReading) ([]MatchEvent, error)
}
