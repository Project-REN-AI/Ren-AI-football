// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka

import (
	"context"
	"errors"

	"github.com/twmb/franz-go/pkg/kerr"
	"github.com/twmb/franz-go/pkg/kgo"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type sender struct {
	client *kgo.Client
	topic  *topic
}

func newSender(client *kgo.Client, name string, configs map[string]*string) *sender {
	return &sender{client: client, topic: newTopic(client, name, configs)}
}

func (s *sender) send(ctx context.Context, record *kgo.Record) (err error) {
	record.Topic = s.topic.name

	ctx, span := startPublishing(ctx, record)
	defer func() { endSpan(span, err) }()

	ready, err := s.topic.ensure(ctx)
	if err != nil {
		return domain.DependencyUnavailable(err)
	}

	if err := s.produce(ctx, record); err != nil {
		s.topic.forget(ready, errors.Is(err, kerr.UnknownTopicID))

		return domain.DependencyUnavailable(err)
	}

	return nil
}

func (s *sender) produce(ctx context.Context, record *kgo.Record) error {
	produced := make(chan error, 1)
	s.client.Produce(ctx, record, func(_ *kgo.Record, err error) { produced <- err })

	select {
	case err := <-produced:
		return err
	case <-ctx.Done():
		return ctx.Err()
	}
}
