// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "time"

type Clock interface {
	Now() time.Time
}

func Allowed(clock Clock, timeout time.Duration) time.Time {
	return clock.Now().Add(timeout).Truncate(time.Second)
}
