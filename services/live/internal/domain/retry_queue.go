// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "context"

// RetryQueue is the port that keeps the MatchEvents that failed until a
// MatchEventSubscription delivers them at a later DeliveryStage.
type RetryQueue interface {
	// Send returns nil once failed is safely kept for its delivery at stage, any but
	// FirstDelivery. It fails only with a DomainError of DependencyUnavailableCode,
	// when it could not tell that by the end of ctx: failed may have been kept, and
	// sending it again is harmless.
	Send(ctx context.Context, stage DeliveryStage, failed FailedMatchEvent) error
}
