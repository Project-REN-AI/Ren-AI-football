// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"time"
)

// Clock is the domain's only source of the current time, and what makes the
// service wait for an instant.
type Clock interface {
	// Now returns the current instant in UTC.
	Now() time.Time
	// WaitUntil returns nil once Now reaches instant, at once if it already did,
	// or the error of ctx when ctx is done, even if instant came.
	WaitUntil(ctx context.Context, instant time.Time) error
}
