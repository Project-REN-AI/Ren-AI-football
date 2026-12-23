// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"sync/atomic"
)

var errDependencyOut = errors.New("the dependency is out")

// FakeReadinessCheck is a domain.ReadinessCheck of a dependency the test
// starts and stops. It is safe for concurrent use.
type FakeReadinessCheck struct {
	out atomic.Bool
}

// NewFakeReadinessCheck returns a FakeReadinessCheck whose dependency answers.
func NewFakeReadinessCheck() *FakeReadinessCheck {
	return &FakeReadinessCheck{}
}

// Stop makes the dependency stop answering.
func (c *FakeReadinessCheck) Stop() {
	c.out.Store(true)
}

// Start makes the dependency answer again.
func (c *FakeReadinessCheck) Start() {
	c.out.Store(false)
}

// Check returns nil while the dependency answers.
func (c *FakeReadinessCheck) Check(ctx context.Context) error {
	if err := ctx.Err(); err != nil {
		return err
	}

	if c.out.Load() {
		return errDependencyOut
	}

	return nil
}
