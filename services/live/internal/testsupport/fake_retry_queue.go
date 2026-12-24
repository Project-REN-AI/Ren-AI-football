// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// FakeRetryQueue is a domain.RetryQueue in memory, over a broker the test stops
// and starts. It is safe for concurrent use.
type FakeRetryQueue struct {
	stages map[domain.DeliveryStage]*fakeLog[domain.FailedMatchEvent]
}

// NewFakeRetryQueue returns an empty FakeRetryQueue.
func NewFakeRetryQueue() *FakeRetryQueue {
	stages := map[domain.DeliveryStage]*fakeLog[domain.FailedMatchEvent]{}
	for _, stage := range domain.DeliveryStages()[1:] {
		stages[stage] = newFakeLog[domain.FailedMatchEvent]()
	}

	return &FakeRetryQueue{stages: stages}
}

// Send keeps failed for its delivery at stage.
func (q *FakeRetryQueue) Send(ctx context.Context, stage domain.DeliveryStage, failed domain.FailedMatchEvent) error {
	return q.stages[stage].send(ctx, failed)
}

// Sent returns what was sent to stage, in order.
func (q *FakeRetryQueue) Sent(stage domain.DeliveryStage) []domain.FailedMatchEvent {
	return q.stages[stage].all()
}

// Stop makes the broker stop answering.
func (q *FakeRetryQueue) Stop() {
	for _, stage := range q.stages {
		stage.Stop()
	}
}

// Start makes the broker answer again.
func (q *FakeRetryQueue) Start() {
	for _, stage := range q.stages {
		stage.Start()
	}
}
