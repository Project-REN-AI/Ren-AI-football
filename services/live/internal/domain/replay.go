// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "time"

const replayLifetime = 24 * time.Hour

// ReplayState is where a Replay is in its life.
type ReplayState string

const (
	// ReplayPlaying is the state of a Replay with events still to publish.
	ReplayPlaying ReplayState = "PLAYING"
	// ReplayCompleted is the state of a Replay whose events were all published.
	ReplayCompleted ReplayState = "COMPLETED"
)

// Active tells whether a Replay in the state still has something to do.
func (s ReplayState) Active() bool {
	return s == ReplayPlaying
}

// Replay is one viewer's reproduction of a Match from the MatchReading it was
// created with. Position is how many of its events were published, which is also
// the index of the last one.
type Replay struct {
	ID          ReplayID
	Match       MatchID
	State       ReplayState
	Speed       Speed
	Position    int
	TotalEvents int
	Reading     MatchReading
	CreatedAt   time.Time
	ExpiresAt   time.Time
}

func newReplay(id ReplayID, match MatchID, reading MatchReading, speed Speed, totalEvents int, now time.Time) Replay {
	createdAt := now.Truncate(time.Millisecond)

	return Replay{
		ID:          id,
		Match:       match,
		State:       ReplayPlaying,
		Speed:       speed,
		TotalEvents: totalEvents,
		Reading:     reading,
		CreatedAt:   createdAt,
		ExpiresAt:   createdAt.Add(replayLifetime),
	}
}

// PublishedNext returns r after the event that follows its Position was
// published, completed if it was the last one.
func (r Replay) PublishedNext() Replay {
	r.Position++

	if r.Position >= r.TotalEvents {
		r.State = ReplayCompleted
	}

	return r
}

// Expired tells whether r no longer exists at now.
func (r Replay) Expired(now time.Time) bool {
	return !now.Before(r.ExpiresAt)
}
