// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package identity holds the adapter of the port that draws ids.
package identity

import (
	"uuid"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// Random is the ReplayIDGenerator that draws from the platform's
// cryptographic randomness.
type Random struct{}

// NewReplayID returns a random UUID.
func (Random) NewReplayID() domain.ReplayID {
	return domain.ReplayID(uuid.NewV4().String())
}
