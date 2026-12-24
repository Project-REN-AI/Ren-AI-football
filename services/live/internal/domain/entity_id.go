// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "regexp"

var entityID = regexp.MustCompile(`^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$`)

// MatchID is the id the catalog gives a Match, a lowercase UUID.
type MatchID string

// PlayerID is the id the catalog gives a Player, a lowercase UUID.
type PlayerID string

// ReplayID is the random id of a Replay, a lowercase UUID. Who knows it can
// read and control the Replay. See ADR-0031.
type ReplayID string

// ParseMatchID returns text as a MatchID, and false if it is not a lowercase
// UUID.
func ParseMatchID(text string) (MatchID, bool) {
	return MatchID(text), entityID.MatchString(text)
}

// ParseReplayID returns text as a ReplayID, and false if it is not a lowercase
// UUID.
func ParseReplayID(text string) (ReplayID, bool) {
	return ReplayID(text), entityID.MatchString(text)
}
