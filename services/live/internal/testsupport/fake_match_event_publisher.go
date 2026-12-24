// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"sync"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// Publication is a MatchEvent and when it was published.
type Publication struct {
	Event domain.MatchEvent
	At    time.Time
}

type fakePublication struct {
	Publication

	malformed bool
}

// FakeMatchEventPublisher is a domain.MatchEventPublisher in memory, over a
// broker the test stops and starts. It is safe for concurrent use.
type FakeMatchEventPublisher struct {
	FakeReadinessCheck

	clock        domain.Clock
	mu           sync.Mutex
	publications []fakePublication
	changed      chan struct{}
}

// NewFakeMatchEventPublisher returns a FakeMatchEventPublisher that published
// nothing and dates what it publishes by clock.
func NewFakeMatchEventPublisher(clock domain.Clock) *FakeMatchEventPublisher {
	return &FakeMatchEventPublisher{clock: clock, changed: make(chan struct{})}
}

// Publish keeps event.
func (p *FakeMatchEventPublisher) Publish(ctx context.Context, event domain.MatchEvent) error {
	if err := p.Check(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	p.mu.Lock()
	defer p.mu.Unlock()

	p.append(fakePublication{Publication: Publication{Event: event, At: p.clock.Now()}})

	return nil
}

// PublishMalformed publishes, where the events of replay go, a message that is no
// MatchEvent.
func (p *FakeMatchEventPublisher) PublishMalformed(replay domain.ReplayID) {
	p.mu.Lock()
	defer p.mu.Unlock()

	p.append(fakePublication{Publication: Publication{Event: domain.MatchEvent{Replay: replay}, At: p.clock.Now()}, malformed: true})
}

func (p *FakeMatchEventPublisher) append(published fakePublication) {
	p.publications = append(p.publications, published)
	p.wakeUp()
}

// Publications returns what was published of replay, in order.
func (p *FakeMatchEventPublisher) Publications(replay domain.ReplayID) []Publication {
	p.mu.Lock()
	defer p.mu.Unlock()

	var published []Publication

	for _, publication := range p.publications {
		if publication.Event.Replay == replay && !publication.malformed {
			published = append(published, publication.Publication)
		}
	}

	return published
}

// Start makes the broker answer again.
func (p *FakeMatchEventPublisher) Start() {
	p.FakeReadinessCheck.Start()

	p.mu.Lock()
	defer p.mu.Unlock()

	p.wakeUp()
}

func (p *FakeMatchEventPublisher) wakeUp() {
	close(p.changed)
	p.changed = make(chan struct{})
}

func (p *FakeMatchEventPublisher) count() int {
	p.mu.Lock()
	defer p.mu.Unlock()

	return len(p.publications)
}

func (p *FakeMatchEventPublisher) await(ctx context.Context, position int) (fakePublication, error) {
	for {
		p.mu.Lock()
		publications, changed := p.publications, p.changed
		p.mu.Unlock()

		if err := ctx.Err(); err != nil {
			return fakePublication{}, err
		}

		if position < len(publications) && p.Check(ctx) == nil {
			return publications[position], nil
		}

		select {
		case <-ctx.Done():
		case <-changed:
		}
	}
}
