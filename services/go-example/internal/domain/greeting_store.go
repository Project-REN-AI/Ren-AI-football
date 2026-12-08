// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "context"

// GreetingStore is the port that keeps greeting messages, every one of them,
// in the order they were saved.
type GreetingStore interface {
	Save(ctx context.Context, message string) error
	Messages(ctx context.Context) ([]string, error)
}
