// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "time"

// Clock is the domain's only source of the current time.
type Clock interface {
	// Now returns the current instant in UTC.
	Now() time.Time
}
