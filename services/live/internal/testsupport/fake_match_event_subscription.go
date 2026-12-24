// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"sync"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// FakeMatchEventSubscription is a domain.MatchEventSubscription in memory to what a
// FakeMatchEventPublisher published and a FakeRetryQueue was sent. Only one Receive
// of each stage may run at a time.
type FakeMatchEventSubscription struct {
	publisher *FakeMatchEventPublisher
	retries   *FakeRetryQueue
	mu        sync.Mutex
	settled   map[domain.DeliveryStage]int
}

// NewFakeMatchEventSubscription returns a FakeMatchEventSubscription to publisher
// and retries that settled nothing.
func NewFakeMatchEventSubscription(publisher *FakeMatchEventPublisher, retries *FakeRetryQueue) *FakeMatchEventSubscription {
	return &FakeMatchEventSubscription{publisher: publisher, retries: retries, settled: map[domain.DeliveryStage]int{}}
}

// Receive hands to settle what was kept for stage and was not settled.
func (s *FakeMatchEventSubscription) Receive(ctx context.Context, stage domain.DeliveryStage, settle func(ctx context.Context, delivery domain.Delivery) error) error {
	for {
		delivery, err := s.await(ctx, stage, s.settledAt(stage))
		if err != nil {
			return err
		}

		if err := settle(ctx, delivery); err != nil {
			return err
		}

		s.mu.Lock()
		s.settled[stage]++
		s.mu.Unlock()
	}
}

// Unsettled returns how many of the messages kept for stage were not settled.
func (s *FakeMatchEventSubscription) Unsettled(stage domain.DeliveryStage) int {
	settled := s.settledAt(stage)

	if stage == domain.FirstDelivery {
		return len(s.publisher.all()) - settled
	}

	return len(s.retries.Sent(stage)) - settled
}

func (s *FakeMatchEventSubscription) settledAt(stage domain.DeliveryStage) int {
	s.mu.Lock()
	defer s.mu.Unlock()

	return s.settled[stage]
}

func (s *FakeMatchEventSubscription) await(ctx context.Context, stage domain.DeliveryStage, position int) (domain.Delivery, error) {
	if stage == domain.FirstDelivery {
		message, err := s.publisher.await(ctx, position)

		return domain.Delivery{Message: message, Event: eventOf(message)}, err
	}

	failed, err := s.retries.stages[stage].await(ctx, position)

	return domain.Delivery{Message: failed.Message, Event: eventOf(failed.Message), FailedAt: failed.FailedAt}, err
}
