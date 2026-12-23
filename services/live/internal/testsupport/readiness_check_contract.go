// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	checkTimeout     = 2 * time.Second
	recoveryDeadline = 30 * time.Second
)

// CheckedDependency is a dependency, answering at first, that a test stops and
// starts, and the ReadinessCheck of it.
type CheckedDependency struct {
	Check domain.ReadinessCheck
	Stop  func(t *testing.T)
	Start func(t *testing.T)
}

// ReadinessCheckContract runs the behaviour every domain.ReadinessCheck keeps
// as subtests of t, one after the other, against the same dependency.
func ReadinessCheckContract(t *testing.T, dependency CheckedDependency) {
	t.Helper()

	t.Run("passes while the dependency answers", func(t *testing.T) {
		if err := check(t, dependency.Check); err != nil {
			t.Errorf("Check() = %v, want nil", err)
		}
	})

	t.Run("fails with the error of a context that is done", func(t *testing.T) {
		ctx, cancel := context.WithCancel(t.Context())
		cancel()

		if err := dependency.Check.Check(ctx); !errors.Is(err, context.Canceled) {
			t.Errorf("Check(canceled) = %v, want %v", err, context.Canceled)
		}
	})

	t.Run("fails while the dependency is out and passes once it is back", func(t *testing.T) {
		dependency.Stop(t)

		if err := check(t, dependency.Check); err == nil {
			t.Error("Check() = nil with the dependency out, want an error")
		}

		dependency.Start(t)

		Eventually(t, recoveryDeadline, func(ctx context.Context) error {
			ctx, cancel := context.WithTimeout(ctx, checkTimeout)
			defer cancel()

			return dependency.Check.Check(ctx)
		})
	})
}

func check(t *testing.T, readiness domain.ReadinessCheck) error {
	t.Helper()

	ctx, cancel := context.WithTimeout(t.Context(), checkTimeout)
	defer cancel()

	return readiness.Check(ctx)
}
