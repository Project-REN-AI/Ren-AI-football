// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	_ "embed"
	"slices"
)

// SyntheticMatch is a Match written for the tests in the format of the StatsBomb
// Open Data, with the ids StatsBomb would give its Teams. ThreeSixty is nil when
// it has no freeze frames.
type SyntheticMatch struct {
	Events     []byte
	ThreeSixty []byte
	HomeTeam   string
	AwayTeam   string
}

const (
	syntheticHomeTeam = "910000001"
	syntheticAwayTeam = "910000002"
)

//go:embed opendata/shootout.events.json
var shootoutEvents []byte

//go:embed opendata/shootout.three-sixty.json
var shootoutThreeSixty []byte

//go:embed opendata/goalless.events.json
var goallessEvents []byte

// ShootoutMatch has every event type, an event with an earlier time than the
// one before it, an own goal, extra time and a penalty shootout. It ends 2-2,
// and 4-2 for the home Team in the shootout.
func ShootoutMatch() SyntheticMatch {
	return SyntheticMatch{
		Events:     slices.Clone(shootoutEvents),
		ThreeSixty: slices.Clone(shootoutThreeSixty),
		HomeTeam:   syntheticHomeTeam,
		AwayTeam:   syntheticAwayTeam,
	}
}

// GoallessMatch is short, ends 0-0 in normal time and has no freeze frames.
func GoallessMatch() SyntheticMatch {
	return SyntheticMatch{Events: slices.Clone(goallessEvents), HomeTeam: syntheticHomeTeam, AwayTeam: syntheticAwayTeam}
}
