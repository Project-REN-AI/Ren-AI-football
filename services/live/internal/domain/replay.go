// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "time"

const replayLifetime = 24 * time.Hour

// ReplayState is where a Replay is in its life.
type ReplayState string

// ReplayPlaying is the state of a Replay with events still to publish.
const ReplayPlaying ReplayState = "PLAYING"

// Replay is one viewer's reproduction of a Match from the MatchReading it was
// created with.
type Replay struct {
	ID          ReplayID
	Match       MatchID
	State       ReplayState
	TotalEvents int
	Reading     MatchReading
	CreatedAt   time.Time
	ExpiresAt   time.Time
}

func newReplay(id ReplayID, match MatchID, reading MatchReading, totalEvents int, now time.Time) Replay {
	createdAt := now.Truncate(time.Millisecond)

	return Replay{
		ID:          id,
		Match:       match,
		State:       ReplayPlaying,
		TotalEvents: totalEvents,
		Reading:     reading,
		CreatedAt:   createdAt,
		ExpiresAt:   createdAt.Add(replayLifetime),
	}
}
