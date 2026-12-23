// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const drawnIDs = 1000

// ReplayIDGeneratorContract checks that every id ids draws is a valid
// domain.ReplayID and never comes twice.
func ReplayIDGeneratorContract(t *testing.T, ids domain.ReplayIDGenerator) {
	t.Helper()

	drawn := map[domain.ReplayID]bool{}

	for range drawnIDs {
		id := ids.NewReplayID()
		if _, valid := domain.ParseReplayID(string(id)); !valid {
			t.Fatalf("NewReplayID() = %q, want a lowercase UUID", id)
		}

		if drawn[id] {
			t.Fatalf("NewReplayID() gave %s twice", id)
		}

		drawn[id] = true
	}
}
