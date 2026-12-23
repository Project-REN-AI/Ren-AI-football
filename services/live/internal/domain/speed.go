// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "slices"

// Speed is how many times faster than the Match a Replay plays.
type Speed int

// RealTime is the Speed at which a Replay lasts as long as the Match, the one of
// who does not choose.
const RealTime Speed = 1

var speeds = []Speed{RealTime, 2, 5, 10, 30}

// ParseSpeed returns times as a Speed, and false if no Replay plays at it.
func ParseSpeed(times int64) (Speed, bool) {
	index := slices.IndexFunc(speeds, func(speed Speed) bool { return int64(speed) == times })
	if index < 0 {
		return 0, false
	}

	return speeds[index], true
}
