// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"slices"
	"sync"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// Publication is a MatchEvent and when it was published.
type Publication struct {
	Event domain.MatchEvent
	At    time.Time
}

// FakeMatchEventPublisher is a domain.MatchEventPublisher in memory, over a
// broker the test stops and starts. It is safe for concurrent use.
type FakeMatchEventPublisher struct {
	FakeReadinessCheck

	clock        domain.Clock
	mu           sync.Mutex
	publications []Publication
}

// NewFakeMatchEventPublisher returns a FakeMatchEventPublisher that published
// nothing and dates what it publishes by clock.
func NewFakeMatchEventPublisher(clock domain.Clock) *FakeMatchEventPublisher {
	return &FakeMatchEventPublisher{clock: clock}
}

// Publish keeps event.
func (p *FakeMatchEventPublisher) Publish(ctx context.Context, event domain.MatchEvent) error {
	if err := p.Check(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	p.mu.Lock()
	defer p.mu.Unlock()

	p.publications = append(p.publications, Publication{Event: event, At: p.clock.Now()})

	return nil
}

// Publications returns what was published of replay, in order.
func (p *FakeMatchEventPublisher) Publications(replay domain.ReplayID) []Publication {
	p.mu.Lock()
	defer p.mu.Unlock()

	return slices.DeleteFunc(slices.Clone(p.publications), func(published Publication) bool { return published.Event.Replay != replay })
}
