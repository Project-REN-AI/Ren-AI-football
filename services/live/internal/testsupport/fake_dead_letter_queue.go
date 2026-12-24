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

// Sent returns what was sent, in order.
func (q *FakeDeadLetterQueue) Sent() []domain.FailedMatchEvent { return q.all() }
