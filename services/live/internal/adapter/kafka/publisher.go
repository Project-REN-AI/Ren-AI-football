// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package kafka holds the adapters of the domain ports over Kafka.
package kafka

import (
	"context"
	"errors"

	"github.com/twmb/franz-go/pkg/kerr"
	"github.com/twmb/franz-go/pkg/kgo"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

var errNoBootstrapServers = errors.New("no kafka bootstrap servers")

// Publisher is a domain.MatchEventPublisher over the topic MatchEventsTopic,
// which it creates on first use, so the service starts, and stays up, while the
// broker is out. It is safe for concurrent use.
type Publisher struct {
	client *kgo.Client
	topic  *topic
}

// NewPublisher returns a Publisher to the cluster reachable at
// bootstrapServers, each one a host:port, without connecting to it. Close
// releases it.
func NewPublisher(bootstrapServers ...string) (*Publisher, error) {
	if len(bootstrapServers) == 0 {
		return nil, errNoBootstrapServers
	}

	client, err := kgo.NewClient(
		kgo.SeedBrokers(bootstrapServers...),
		kgo.AllowIdempotentProduceCancellation(),
		kgo.ProducerLinger(0),
		kgo.WithLogger(defaultLogger{}),
	)
	if err != nil {
		return nil, err
	}

	return &Publisher{client: client, topic: newTopic(client)}, nil
}

// Publish returns nil once every in-sync replica of the topic has event, whose
// message carries the W3C trace context.
func (p *Publisher) Publish(ctx context.Context, event domain.MatchEvent) (err error) {
	record, err := Record(event)
	if err != nil {
		return err
	}

	ctx, span := startPublishing(ctx, record)
	defer func() { endSpan(span, err) }()

	ready, err := p.topic.ensure(ctx)
	if err != nil {
		return domain.DependencyUnavailable(err)
	}

	if err := p.produce(ctx, record); err != nil {
		p.topic.forget(ready, errors.Is(err, kerr.UnknownTopicID))

		return domain.DependencyUnavailable(err)
	}

	return nil
}

func (p *Publisher) produce(ctx context.Context, record *kgo.Record) error {
	produced := make(chan error, 1)
	p.client.Produce(ctx, record, func(_ *kgo.Record, err error) { produced <- err })

	select {
	case err := <-produced:
		return err
	case <-ctx.Done():
		return ctx.Err()
	}
}

// Close releases the connections to the cluster, after which every Publish fails.
func (p *Publisher) Close() {
	p.client.Close()
}
