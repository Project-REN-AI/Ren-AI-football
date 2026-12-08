// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package clock

import "time"

// System is the Clock that reads the platform wall clock.
type System struct{}

// Now returns the platform's current time in UTC.
func (System) Now() time.Time {
	return time.Now().UTC()
}
