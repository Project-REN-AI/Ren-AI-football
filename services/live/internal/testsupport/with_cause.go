// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"errors"
	"fmt"
)

// WithCause returns err for the message of a failed test: a DomainError never
// tells its cause by itself, and a test needs it to say why a dependency failed.
func WithCause(err error) error {
	if cause := errors.Unwrap(err); cause != nil {
		return fmt.Errorf("%w (cause: %w)", err, cause)
	}

	return err
}
