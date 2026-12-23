// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// ClockContract runs the behaviour every domain.Clock keeps as subtests of t.
func ClockContract(t *testing.T, clock domain.Clock) {
	t.Helper()

	t.Run("tells a non-zero instant in UTC", func(t *testing.T) {
		t.Parallel()

		now := clock.Now()
		if now.IsZero() {
			t.Errorf("Now() = %v, want a non-zero instant", now)
		}
		if now.Location() != time.UTC {
			t.Errorf("Now() location = %v, want UTC", now.Location())
		}
	})

	t.Run("never goes back between two reads", func(t *testing.T) {
		t.Parallel()

		first := clock.Now()
		second := clock.Now()
		if second.Before(first) {
			t.Errorf("second Now() = %v, before the first %v", second, first)
		}
	})
}
