// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"slices"
	"time"
)

const replayLifetime = 24 * time.Hour

// AbandonedAfter is how long a Replay waits for someone to watch it before it
// ends, unless the service is set up otherwise.
const AbandonedAfter = 10 * time.Minute

// MaxActiveReplays is how many Replays may be active at the same time, unless the
// service is set up otherwise.
const MaxActiveReplays = 10

// ReplayNotActiveCode is the ProblemCode of a command to a Replay that is
// completed or ended.
const ReplayNotActiveCode ProblemCode = "live.replay-not-active"

// ReplayState is where a Replay is in its life.
type ReplayState string

const (
	// ReplayPlaying is the state of a Replay that someone watches, with events still
	// to publish.
	ReplayPlaying ReplayState = "PLAYING"
	// ReplayPaused is the state of a Replay with events still to publish that
	// publishes none, because nobody watches it or its viewer asked for a pause.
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

func ReplayStates() []ReplayState {
	return []ReplayState{ReplayPlaying, ReplayPaused, ReplayCompleted, ReplayEnded}
}

// Replay is one viewer's reproduction of a Match from the MatchReading it was
// created with. Position is how many of its events were published, which is also
// the index of the last one. PauseRequested is true only while the Replay is
// paused because its viewer asked, a pause that only a ReplayCommand undoes.
// HasFreezeFrames tells whether any of its events has a FreezeFrame, and is nil when
// that is not known, in a Replay created before it was recorded.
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

	PauseRequested  bool
	HasFreezeFrames *bool
}

func newReplay(id ReplayID, match MatchID, reading MatchReading, speed Speed, events []MatchEvent, now time.Time) Replay {
	createdAt := now.Truncate(time.Millisecond)
	hasFreezeFrames := slices.ContainsFunc(events, func(event MatchEvent) bool { return event.FreezeFrame != nil })

	return Replay{
		ID:          id,
		Match:       match,
		State:       ReplayPaused,
		Speed:       speed,
		TotalEvents: len(events),
		Reading:     reading,
		CreatedAt:   createdAt,
		ExpiresAt:   createdAt.Add(replayLifetime),

		HasFreezeFrames: &hasFreezeFrames,
	}
}

// Attended returns r publishing its events if it is watched and publishing nothing
// if not, or r itself if it is not active or its viewer asked for a pause.
func (r Replay) Attended(watched bool) Replay {
	switch {
	case r.PauseRequested:
		return r
	case watched:
		return r.movedTo(ReplayPlaying)
	default:
		return r.movedTo(ReplayPaused)
	}
}

// Ended returns r stopped for good, or r itself if it is not active.
func (r Replay) Ended() Replay {
	return r.movedTo(ReplayEnded)
}

func (r Replay) movedTo(state ReplayState) Replay {
	if r.State.Active() {
		r.State = state
		r.PauseRequested = r.PauseRequested && state == ReplayPaused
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
		return r.movedTo(ReplayCompleted)
	}

	return r
}

// Expired tells whether r no longer exists at now.
func (r Replay) Expired(now time.Time) bool {
	return !now.Before(r.ExpiresAt)
}
