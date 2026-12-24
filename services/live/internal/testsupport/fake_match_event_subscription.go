// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"sync"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// FakeMatchEventSubscription is a domain.MatchEventSubscription in memory to what a
// FakeMatchEventPublisher published. Only one Receive may run at a time.
type FakeMatchEventSubscription struct {
	publisher *FakeMatchEventPublisher
	mu        sync.Mutex
	settled   map[int]struct{}
}

// NewFakeMatchEventSubscription returns a FakeMatchEventSubscription to publisher
// that settled nothing.
func NewFakeMatchEventSubscription(publisher *FakeMatchEventPublisher) *FakeMatchEventSubscription {
	return &FakeMatchEventSubscription{publisher: publisher, settled: map[int]struct{}{}}
}

// Receive hands to settle what the publisher published and was not settled. A
// message that does not settle holds only its Replay, until the next Receive.
func (s *FakeMatchEventSubscription) Receive(ctx context.Context, settle func(ctx context.Context, published domain.Publication) error) error {
	held := map[domain.ReplayID]struct{}{}

	for next := 0; ; next++ {
		published, err := s.publisher.await(ctx, next)
		if err != nil {
			return err
		}

		replay := published.Event.Replay
		if _, waits := held[replay]; waits || s.isSettled(next) {
			continue
		}

		if published.malformed || settle(ctx, published.Publication) != nil {
			held[replay] = struct{}{}

			continue
		}

		s.mu.Lock()
		s.settled[next] = struct{}{}
		s.mu.Unlock()
	}
}

// Unsettled returns how many of the events published were not settled.
func (s *FakeMatchEventSubscription) Unsettled() int {
	published := s.publisher.count()

	s.mu.Lock()
	defer s.mu.Unlock()

	return published - len(s.settled)
}

func (s *FakeMatchEventSubscription) isSettled(position int) bool {
	s.mu.Lock()
	defer s.mu.Unlock()

	_, settled := s.settled[position]

	return settled
}
