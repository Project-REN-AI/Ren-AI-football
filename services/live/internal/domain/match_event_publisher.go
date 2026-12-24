// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "context"

// MatchEventPublisher is the port that hands the MatchEvents of the Replays to
// who consumes them.
type MatchEventPublisher interface {
	// Publish returns nil once event is safely kept for its consumers, after every
	// event of the same Replay published before it. It fails with a DomainError of
	// DependencyUnavailableCode when it could not tell that by the end of ctx: the
	// event may have been published, and publishing it again is harmless.
	Publish(ctx context.Context, event MatchEvent) error
}

// MatchEventRepublisher is a MatchEventPublisher that also hands to its consumers,
// once more, a message published before.
type MatchEventRepublisher interface {
	MatchEventPublisher
	// Republish does with the Key, the Index and the Value of message, as they are,
	// what Publish does with an event. It ignores its PublishedAt: the message counts
	// as published now.
	Republish(ctx context.Context, message MatchEventMessage) error
}
