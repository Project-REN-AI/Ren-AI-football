// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "context"

// ReplayNotFoundCode is the ProblemCode of a Replay that never existed or
// expired.
const ReplayNotFoundCode ProblemCode = "live.replay-not-found"

// ReplayNotFound returns the DomainError of the missing Replay with id.
func ReplayNotFound(id ReplayID) *DomainError {
	return NewDomainError(ReplayNotFoundCode, "No Replay has the id "+string(id)+".")
}

// ReplayStore is the port that keeps the state of the Replays until they
// expire. Each method fails with a DomainError of DependencyUnavailableCode
// when the store does not answer.
type ReplayStore interface {
	// Create keeps replay until its ExpiresAt; past it, keeps nothing.
	Create(ctx context.Context, replay Replay) error
	// Discard leaves no Replay with id, not even when a Create that failed for it
	// takes effect later.
	Discard(ctx context.Context, id ReplayID) error
	// Get returns the Replay with id, or a DomainError of ReplayNotFoundCode.
	Get(ctx context.Context, id ReplayID) (Replay, error)
	// SaveProgress keeps the State and the Position of replay, and nothing else of
	// it, until its ExpiresAt. It does nothing for a Replay the store does not have.
	SaveProgress(ctx context.Context, replay Replay) error
	// Active returns the ids of the Replays in an active ReplayState, in any order.
	Active(ctx context.Context) ([]ReplayID, error)
}
