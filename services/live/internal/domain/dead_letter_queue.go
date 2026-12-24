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
}
