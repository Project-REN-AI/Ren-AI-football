// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// FakeDeadLetterQueue is a domain.DeadLetterQueue in memory, over a broker the
// test stops and starts. It is safe for concurrent use.
type FakeDeadLetterQueue struct {
	*fakeLog[domain.FailedMatchEvent]
}

// NewFakeDeadLetterQueue returns an empty FakeDeadLetterQueue.
func NewFakeDeadLetterQueue() *FakeDeadLetterQueue {
	return &FakeDeadLetterQueue{fakeLog: newFakeLog[domain.FailedMatchEvent]()}
}

// Send keeps failed.
func (q *FakeDeadLetterQueue) Send(ctx context.Context, failed domain.FailedMatchEvent) error {
	return q.send(ctx, failed)
}

// Read hands to each what was sent before it was called.
func (q *FakeDeadLetterQueue) Read(ctx context.Context, each func(ctx context.Context, failed domain.FailedMatchEvent) error) error {
	kept := q.all()

	if err := q.Check(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	for _, failed := range kept {
		if err := q.Check(ctx); err != nil {
			return domain.DependencyUnavailable(err)
		}

		if err := each(ctx, failed); err != nil {
			return err
		}
	}

	return nil
}

// Sent returns what was sent, in order.
func (q *FakeDeadLetterQueue) Sent() []domain.FailedMatchEvent { return q.all() }
