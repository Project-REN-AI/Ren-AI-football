// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const shortWait = 20 * time.Millisecond

// ClockContract runs the behaviour every domain.Clock keeps as subtests of t,
// one after the other. pass makes a duration go by on a clock that does not move
// alone.
func ClockContract(t *testing.T, clock domain.Clock, pass func(time.Duration)) {
	t.Helper()

	t.Run("tells a non-zero instant in UTC", func(t *testing.T) {
		now := clock.Now()
		if now.IsZero() {
			t.Errorf("Now() = %v, want a non-zero instant", now)
		}
		if now.Location() != time.UTC {
			t.Errorf("Now() location = %v, want UTC", now.Location())
		}
	})

	t.Run("never goes back between two reads", func(t *testing.T) {
		first := clock.Now()
		second := clock.Now()
		if second.Before(first) {
			t.Errorf("second Now() = %v, before the first %v", second, first)
		}
	})

	t.Run("waits until the instant and not less", func(t *testing.T) {
		instant := clock.Now().Add(shortWait)
		waited := make(chan error, 1)

		go func() { waited <- clock.WaitUntil(t.Context(), instant) }()

		pass(shortWait)

		if err := <-waited; err != nil || clock.Now().Before(instant) {
			t.Errorf("WaitUntil() = %v at %v, want nil from %v on", err, clock.Now(), instant)
		}
	})

	t.Run("does not wait for an instant that came", func(t *testing.T) {
		for _, instant := range []time.Time{clock.Now(), clock.Now().Add(-time.Hour)} {
			if err := clock.WaitUntil(t.Context(), instant); err != nil {
				t.Errorf("WaitUntil(%v) = %v", instant, err)
			}
		}
	})

	t.Run("stops waiting when the context is done", func(t *testing.T) {
		ctx, cancel := context.WithCancel(t.Context())
		waited := make(chan error, 1)

		go func() { waited <- clock.WaitUntil(ctx, clock.Now().Add(time.Hour)) }()

		cancel()

		if err := <-waited; !errors.Is(err, context.Canceled) {
			t.Errorf("WaitUntil() = %v, want %v", err, context.Canceled)
		}

		if err := clock.WaitUntil(ctx, clock.Now().Add(-time.Hour)); !errors.Is(err, context.Canceled) {
			t.Errorf("WaitUntil() of an instant that came = %v, want %v", err, context.Canceled)
		}
	})
}
