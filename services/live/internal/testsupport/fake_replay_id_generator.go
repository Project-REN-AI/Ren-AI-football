// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"fmt"
	"sync/atomic"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// FakeReplayIDGenerator is a domain.ReplayIDGenerator that counts from 1. It is
// safe for concurrent use.
type FakeReplayIDGenerator struct {
	drawn atomic.Int64
}

// NewReplayID returns the next id.
func (g *FakeReplayIDGenerator) NewReplayID() domain.ReplayID {
	return domain.ReplayID(fmt.Sprintf("00000000-0000-4000-8000-%012d", g.drawn.Add(1)))
}
