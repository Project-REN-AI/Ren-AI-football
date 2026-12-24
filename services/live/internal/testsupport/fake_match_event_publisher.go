// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"encoding/json/v2"
	"strconv"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type FakeMatchEventRepublisher = FakeMatchEventPublisher

// FakeMatchEventPublisher is a domain.MatchEventRepublisher in memory, over a
// broker the test stops and starts. It is safe for concurrent use.
type FakeMatchEventPublisher struct {
	*fakeLog[domain.MatchEventMessage]

	clock domain.Clock
}

// NewFakeMatchEventPublisher returns a FakeMatchEventPublisher that published
// nothing and dates what it publishes by clock.
func NewFakeMatchEventPublisher(clock domain.Clock) *FakeMatchEventPublisher {
	return &FakeMatchEventPublisher{fakeLog: newFakeLog[domain.MatchEventMessage](), clock: clock}
}

// Publish keeps event.
func (p *FakeMatchEventPublisher) Publish(ctx context.Context, event domain.MatchEvent) error {
	message, err := messageOf(event)
	if err != nil {
		return err
	}

	return p.Republish(ctx, message)
}

// Republish keeps message where the events go, whatever it holds.
func (p *FakeMatchEventPublisher) Republish(ctx context.Context, message domain.MatchEventMessage) error {
	message.PublishedAt = p.clock.Now().Truncate(time.Millisecond)

	return p.send(ctx, message)
}

// Messages returns every message published, in order.
func (p *FakeMatchEventPublisher) Messages() []domain.MatchEventMessage { return p.all() }

// Publications returns the events published of replay, in order.
func (p *FakeMatchEventPublisher) Publications(replay domain.ReplayID) []domain.Publication {
	var published []domain.Publication

	for _, message := range p.all() {
		if event := eventOf(message); event != nil && event.Replay == replay {
			published = append(published, domain.Publication{Event: *event, At: message.PublishedAt})
		}
	}

	return published
}

func messageOf(event domain.MatchEvent) (domain.MatchEventMessage, error) {
	value, err := json.Marshal(event)

	return domain.MatchEventMessage{Key: string(event.Replay), Index: strconv.Itoa(event.Index), Value: value}, err
}

func eventOf(message domain.MatchEventMessage) *domain.MatchEvent {
	var event domain.MatchEvent
	if err := json.Unmarshal(message.Value, &event); err != nil {
		return nil
	}

	return &event
}
