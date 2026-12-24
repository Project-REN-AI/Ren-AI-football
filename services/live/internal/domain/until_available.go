// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"errors"
	"time"
)

const (
	attemptTimeout = time.Minute

	firstRetryDelay = time.Second
	lastRetryDelay  = 30 * time.Second
)

// UntilAvailable calls attempt until it returns anything but a DomainError of
// DependencyUnavailableCode, and returns that, or the error of ctx when ctx is
// done. Before it waits to try again, it tells onOut how long and why.
func UntilAvailable(ctx context.Context, clock Clock, attempt func(ctx context.Context) error, onOut func(delay time.Duration, cause error)) error {
	for delay := firstRetryDelay; ; delay = min(2*delay, lastRetryDelay) {
		err := within(ctx, attemptTimeout, attempt)
		if err == nil || !isUnavailable(err) {
			return err
		}

		if ctx.Err() != nil {
			return ctx.Err()
		}

		onOut(delay, errors.Unwrap(err))

		if err := clock.WaitUntil(ctx, clock.Now().Add(delay)); err != nil {
			return err
		}
	}
}

func within(ctx context.Context, timeout time.Duration, attempt func(ctx context.Context) error) error {
	ctx, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()

	return attempt(ctx)
}

func isUnavailable(err error) bool {
	var refused *DomainError

	return errors.As(err, &refused) && refused.Code() == DependencyUnavailableCode
}
