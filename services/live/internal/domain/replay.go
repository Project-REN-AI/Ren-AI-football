// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "time"

const replayLifetime = 24 * time.Hour

// AbandonedAfter is how long a Replay waits for someone to watch it before it
// ends, unless the service is set up otherwise.
const AbandonedAfter = 10 * time.Minute

// ReplayState is where a Replay is in its life.
type ReplayState string

const (
	// ReplayPlaying is the state of a Replay that someone watches, with events still
	// to publish.
	ReplayPlaying ReplayState = "PLAYING"
	// ReplayPaused is the state of a Replay with events still to publish that
	// publishes none, as one that nobody watches.
	ReplayPaused ReplayState = "PAUSED"
	// ReplayCompleted is the state of a Replay whose events were all published.
	ReplayCompleted ReplayState = "COMPLETED"
	// ReplayEnded is the state of a Replay that stopped before its last event for
	// good.
	ReplayEnded ReplayState = "ENDED"
)

// Active tells whether a Replay in the state still has something to do.
func (s ReplayState) Active() bool {
	return s == ReplayPlaying || s == ReplayPaused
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
		State:       ReplayPaused,
		Speed:       speed,
		TotalEvents: totalEvents,
		Reading:     reading,
		CreatedAt:   createdAt,
		ExpiresAt:   createdAt.Add(replayLifetime),
	}
}

// Paused returns r publishing nothing, or r itself if it is not active.
func (r Replay) Paused() Replay {
	return r.movedTo(ReplayPaused)
}

// Resumed returns r publishing its events, or r itself if it is not active.
func (r Replay) Resumed() Replay {
	return r.movedTo(ReplayPlaying)
}

// Ended returns r stopped for good, or r itself if it is not active.
func (r Replay) Ended() Replay {
	return r.movedTo(ReplayEnded)
}

func (r Replay) movedTo(state ReplayState) Replay {
	if r.State.Active() {
		r.State = state
	}

	return r
}

// PublishedNext returns r after the event that follows its Position was
// published, completed if it was the last one, or r itself if it is not active.
func (r Replay) PublishedNext() Replay {
	if !r.State.Active() {
		return r
	}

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
