// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "context"

// ReadinessCheck is the port that tells whether a dependency the service
// cannot work without answers now.
type ReadinessCheck interface {
	// Check returns nil if the dependency answered, and why it did not
	// otherwise. It returns as soon as ctx is done.
	Check(ctx context.Context) error
}
