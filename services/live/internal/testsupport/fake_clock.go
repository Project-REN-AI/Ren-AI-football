// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"sync"
	"time"
)

// FakeClock is a domain.Clock that stands still until the test advances it. It
// is safe for concurrent use.
type FakeClock struct {
	mu    sync.Mutex
	now   time.Time
	moved chan struct{}
}

// NewFakeClock returns a FakeClock standing at start, told in UTC.
func NewFakeClock(start time.Time) *FakeClock {
	return &FakeClock{now: start.UTC(), moved: make(chan struct{})}
}

// Now returns the instant the clock stands at, in UTC.
func (c *FakeClock) Now() time.Time {
	c.mu.Lock()
	defer c.mu.Unlock()

	return c.now
}

// WaitUntil returns nil once Advance took the clock to instant, or the error of
// ctx when it is done.
func (c *FakeClock) WaitUntil(ctx context.Context, instant time.Time) error {
	for {
		if err := ctx.Err(); err != nil {
			return err
		}

		now, moved := c.read()
		if !now.Before(instant) {
			return nil
		}

		select {
		case <-ctx.Done():
		case <-moved:
		}
	}
}

func (c *FakeClock) read() (time.Time, <-chan struct{}) {
	c.mu.Lock()
	defer c.mu.Unlock()

	return c.now, c.moved
}

// Advance moves the clock forward by d.
func (c *FakeClock) Advance(d time.Duration) {
	c.mu.Lock()
	defer c.mu.Unlock()

	c.now = c.now.Add(d)
	close(c.moved)
	c.moved = make(chan struct{})
}
