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

// Delivery is a message a MatchEventSubscription delivers. Event is nil when the
// message is no MatchEvent. FailedAt is when its last attempt failed, zero at
// FirstDelivery.
type Delivery struct {
	Message  MatchEventMessage
	Event    *MatchEvent
	FailedAt time.Time
}

// MatchEventSubscription is the port that delivers, at least once each, the
// messages a MatchEventPublisher keeps, at FirstDelivery, and those a RetryQueue
// keeps, at the stage they were sent to.
type MatchEventSubscription interface {
	// Receive hands to settle, one at a time, each message of stage not settled yet,
	// those with one Key in the order they were kept, waiting for more until ctx is
	// done. It hands a message over at once: who receives it waits for its Delay. A
	// message is settled only once settle returns nil; when settle fails, Receive
	// returns that error, and the message comes again to the next Receive, before
	// those kept after it. Receive waits for a broker that is out, and returns the
	// error of ctx a few seconds after ctx is done at the latest, whether the broker
	// is out or not. The stages are received apart, each by one Receive at a time.
	Receive(ctx context.Context, stage DeliveryStage, settle func(ctx context.Context, delivery Delivery) error) error
}
