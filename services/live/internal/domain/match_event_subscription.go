// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"time"
)

// Publication is a MatchEvent and when it was published.
type Publication struct {
	Event MatchEvent
	At    time.Time
}

// MatchEventSubscription is the port that delivers the MatchEvents a
// MatchEventPublisher keeps, at least once each.
type MatchEventSubscription interface {
	// Receive hands to settle, one at a time, each event not settled yet, those of
	// one Replay in the order they were published, waiting for more until ctx is
	// done. An event is settled only once settle returns nil. One that settle
	// refuses, or a message that is no MatchEvent, holds the later events of its
	// Replay, and maybe those of some others, but not of all: it comes again to this
	// Receive or to the next one, and they come after it. Receive waits for a broker
	// that is out, and returns the error of ctx a few seconds after ctx is done at
	// the latest, whether the broker is out or not.
	Receive(ctx context.Context, settle func(ctx context.Context, published Publication) error) error
}
