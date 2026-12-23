// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

// ReplayIDGenerator is the port that draws the ids of the Replays.
type ReplayIDGenerator interface {
	// NewReplayID returns an id never returned before, which nobody can guess
	// from the others.
	NewReplayID() ReplayID
}
