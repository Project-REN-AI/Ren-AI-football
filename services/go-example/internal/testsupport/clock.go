// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"sync"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
)

// FakeClock is a Clock that stands still until the test advances it. It is safe for concurrent use.
type FakeClock struct {
	mu  sync.Mutex
	now time.Time
}

// NewFakeClock returns a FakeClock standing at start, told in UTC.
func NewFakeClock(start time.Time) *FakeClock {
	return &FakeClock{now: start.UTC()}
}

// Now returns the instant the clock stands at, in UTC.
func (c *FakeClock) Now() time.Time {
	c.mu.Lock()
	defer c.mu.Unlock()

	return c.now
}

// Advance moves the clock forward by d.
func (c *FakeClock) Advance(d time.Duration) {
	c.mu.Lock()
	defer c.mu.Unlock()

	c.now = c.now.Add(d)
}

// ClockContract checks that the Clock built by newClock behaves as the domain expects any Clock to:
// it tells a non-zero instant in UTC and never goes back between two reads.
func ClockContract(t *testing.T, newClock func(t *testing.T) domain.Clock) {
	t.Helper()

	t.Run("tells a non-zero instant in UTC", func(t *testing.T) {
		t.Parallel()

		now := newClock(t).Now()
		if now.IsZero() {
			t.Errorf("Now() = %v, want a non-zero instant", now)
		}
		if now.Location() != time.UTC {
			t.Errorf("Now() location = %v, want UTC", now.Location())
		}
	})

	t.Run("never goes back between two reads", func(t *testing.T) {
		t.Parallel()

		clock := newClock(t)
		first := clock.Now()
		second := clock.Now()
		if second.Before(first) {
			t.Errorf("second Now() = %v, before the first %v", second, first)
		}
	})
}
