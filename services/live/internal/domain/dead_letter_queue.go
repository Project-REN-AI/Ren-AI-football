// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "context"

// DeadLetterQueue is the port that keeps, for 7 days, the MatchEvents that no
// retry will try again.
type DeadLetterQueue interface {
	// Send returns nil once failed is safely kept. It fails only with a DomainError
	// of DependencyUnavailableCode, when it could not tell that by the end of ctx:
	// failed may have been kept, and sending it again is harmless.
	Send(ctx context.Context, failed FailedMatchEvent) error
	// Read hands to each, one at a time, every message kept when Read was called
	// and still retained, those with one Key in the order they were kept. It keeps no
	// position, so the next Read starts over. It stops at the first error of each and
	// returns it. It fails with a DomainError of DependencyUnavailableCode when the
	// queue does not answer by the end of ctx or stops answering. The ctx handed to
	// each belongs to the trace the message carries, if any.
	Read(ctx context.Context, each func(ctx context.Context, failed FailedMatchEvent) error) error
}
