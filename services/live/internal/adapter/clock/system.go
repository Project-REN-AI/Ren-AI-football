// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package clock holds the adapter of the Clock port over the platform clock.
package clock

import (
	"context"
	"time"
)

// System is the Clock that reads the platform wall clock.
type System struct{}

// Now returns the platform's current time in UTC.
func (System) Now() time.Time {
	return time.Now().UTC()
}

// WaitUntil returns nil once instant comes, or the error of ctx when it is done.
func (System) WaitUntil(ctx context.Context, instant time.Time) error {
	timer := time.NewTimer(time.Until(instant))
	defer timer.Stop()

	select {
	case <-ctx.Done():
	case <-timer.C:
	}

	return ctx.Err()
}
