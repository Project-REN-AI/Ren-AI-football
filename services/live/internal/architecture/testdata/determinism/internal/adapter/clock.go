// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package adapter

import (
	"math/rand/v2"
	"time"
)

func Now() time.Time {
	return time.Now().Add(time.Duration(rand.IntN(2)))
}
