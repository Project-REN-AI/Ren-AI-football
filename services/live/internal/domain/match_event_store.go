// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"time"
)

// MatchEventStore is the port that keeps the MatchEvents of the Replays, each one
// by its Replay and its index, until the Replay expires. Each method fails with a
// DomainError of DependencyUnavailableCode when the store does not answer: what it
// was asked to keep may have been kept, and asking again is harmless.
type MatchEventStore interface {
	// Store keeps event until expiresAt and returns true; past it, keeps nothing and
	// returns false. Keeping the same event again changes nothing. See ADR-0030.
	Store(ctx context.Context, event MatchEvent, expiresAt time.Time) (bool, error)
	// Contains tells whether the store has the event of replay with index.
	Contains(ctx context.Context, replay ReplayID, index int) (bool, error)
	// StoredIndexes returns, in order, the index of every event of replay.
	StoredIndexes(ctx context.Context, replay ReplayID) ([]int, error)
	// Events returns, in the order of their index, the first limit events of replay
	// whose index is from first to last, both included.
	Events(ctx context.Context, replay ReplayID, first, last, limit int) ([]MatchEvent, error)
	// ScoreboardEvents returns, in the order of their index, the events of replay up
	// to the index last, included, for which ChangesScoreboard is true.
	ScoreboardEvents(ctx context.Context, replay ReplayID, last int) ([]MatchEvent, error)
}
