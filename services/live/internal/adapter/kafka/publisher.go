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

const (
	matchEventBatchMaxBytes = 1_000_012
	failedMessageMaxBytes   = 2 << 20
)

// Publisher is a domain.MatchEventPublisher over the topic MatchEventsTopic,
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
		kgo.ProducerBatchMaxBytesFn(batchMaxBytes),
		kgo.MetadataMinAge(topicLookupInterval),
		kgo.WithLogger(defaultLogger{}),
	)
	if err != nil {
		return nil, err
	}

	return &Publisher{client: client, sender: newSender(client, MatchEventsTopic, matchEventsConfigs())}, nil
}

func batchMaxBytes(topic string) int32 {
	if topic == MatchEventsTopic {
		return matchEventBatchMaxBytes
	}

	return failedMessageMaxBytes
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

// Close releases the connections to the cluster, after which every Publish, and
// every Send of the queues of p, fails.
func (p *Publisher) Close() {
	p.client.Close()
}
