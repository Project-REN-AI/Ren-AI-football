// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"testing"
	"time"
)

const pollInterval = 50 * time.Millisecond

// Eventually polls attempt until it returns nil, failing t with its last
// error if it has not by deadline. The context of an attempt ends with the
// deadline.
func Eventually(t testing.TB, deadline time.Duration, attempt func(ctx context.Context) error) {
	t.Helper()

	ctx, cancel := context.WithTimeout(t.Context(), deadline)
	defer cancel()

	ticker := time.NewTicker(pollInterval)
	defer ticker.Stop()

	for {
		err := attempt(ctx)
		if err == nil {
			return
		}

		select {
		case <-ctx.Done():
			t.Fatalf("not within %v: %v", deadline, err)
		case <-ticker.C:
		}
	}
}
