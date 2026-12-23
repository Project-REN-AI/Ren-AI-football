// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import "time"

func Wait() time.Time {
	time.Sleep(time.Millisecond)

	return time.Now()
}
