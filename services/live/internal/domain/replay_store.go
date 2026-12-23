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
	// Get returns the Replay with id, or a DomainError of ReplayNotFoundCode.
	Get(ctx context.Context, id ReplayID) (Replay, error)
}
