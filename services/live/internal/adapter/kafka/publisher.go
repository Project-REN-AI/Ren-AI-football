// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package kafka holds the adapters of the domain ports over Kafka.
package kafka

import (
	"context"
	"errors"

	"github.com/twmb/franz-go/pkg/kgo"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

var errNoBootstrapServers = errors.New("no kafka bootstrap servers")

// Publisher is a domain.MatchEventRepublisher over the topic MatchEventsTopic,
// which it creates on first use, so the service starts, and stays up, while the
// broker is out. It is safe for concurrent use.
type Publisher struct {
	client *kgo.Client
	sender *sender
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
		kgo.ProducerBatchMaxBytes(failedMessageMaxBytes),
		kgo.MetadataMinAge(topicLookupInterval),
		kgo.WithLogger(defaultLogger{}),
	)
	if err != nil {
		return nil, err
	}

	return &Publisher{client: client, sender: newSender(client, MatchEventsTopic, matchEventsConfigs())}, nil
}

// Publish returns nil once every in-sync replica of the topic has event, whose
// message carries the W3C trace context.
func (p *Publisher) Publish(ctx context.Context, event domain.MatchEvent) error {
	record, err := Record(event)
	if err != nil {
		return err
	}

	return p.sender.send(ctx, record)
}

// Republish returns nil once every in-sync replica of the topic has a message
// with the key, the index header and the value of message, dated now, which
// carries the W3C trace context and no other header.
func (p *Publisher) Republish(ctx context.Context, message domain.MatchEventMessage) error {
	return p.sender.send(ctx, recordOf(message))
}

// Close releases the connections to the cluster, after which every Publish and
// Republish, and every Send of the queues of p, fails.
func (p *Publisher) Close() {
	p.client.Close()
}
