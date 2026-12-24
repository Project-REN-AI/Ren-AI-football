// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka

import (
	"context"
	"errors"
	"log/slog"
	"slices"
	"time"

	"github.com/twmb/franz-go/pkg/kerr"
	"github.com/twmb/franz-go/pkg/kgo"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	consumerGroup       = "live-match-event-store"
	commitInterval      = time.Second
	finalCommitTimeout  = 2 * time.Second
	topicLookupInterval = time.Second
	heartbeatInterval   = 2 * time.Second

	// The partitions of a run that crashed stay with it until its session ends:
	// https://kafka.apache.org/documentation/#consumerconfigs_session.timeout.ms
	sessionTimeout = 10 * time.Second
)

// Subscription is a domain.MatchEventSubscription over one topic for each
// stage, each with its own consumer group. It waits for a topic that does not
// exist yet.
type Subscription struct {
	options []kgo.Opt
	schema  *contract.Schema
}

// NewSubscription returns a Subscription to the cluster reachable at
// bootstrapServers, each one a host:port, without connecting to it. It takes only
// the messages the JSON Schema at schemaPath allows.
func NewSubscription(schemaPath string, bootstrapServers ...string) (*Subscription, error) {
	if len(bootstrapServers) == 0 {
		return nil, errNoBootstrapServers
	}

	schema, err := contract.LoadFile(schemaPath)
	if err != nil {
		return nil, err
	}

	options := []kgo.Opt{
		kgo.SeedBrokers(bootstrapServers...),
		kgo.ConsumeResetOffset(kgo.NewOffset().AtStart()),
		kgo.SessionTimeout(sessionTimeout),
		kgo.HeartbeatInterval(heartbeatInterval),
		kgo.AutoCommitMarks(),
		kgo.AutoCommitInterval(commitInterval),
		kgo.MetadataMinAge(topicLookupInterval),
		kgo.WithLogger(defaultLogger{}),
	}
	subscription := &Subscription{options: options, schema: schema}
	if err := kgo.ValidateOpts(subscription.optionsOf(domain.FirstDelivery)...); err != nil {
		return nil, err
	}

	return subscription, nil
}

func (s *Subscription) optionsOf(stage domain.DeliveryStage) []kgo.Opt {
	group := consumerGroup
	if stage != domain.FirstDelivery {
		group += "-" + stage.String()
	}

	return append(slices.Clone(s.options), kgo.ConsumerGroup(group), kgo.ConsumeTopics(topicOf(stage)))
}

// Receive commits the offset of a message only after settle returned nil for it
// and for every message before it in its partition. While settle waits, the
// partitions may move to another member of the group. It hands over the messages
// already read in the order of their timestamps, except where that would break
// the order of a partition.
func (s *Subscription) Receive(ctx context.Context, stage domain.DeliveryStage, settle func(ctx context.Context, delivery domain.Delivery) error) error {
	for {
		// A client never goes on by itself with a topic deleted and created again:
		// https://pkg.go.dev/github.com/twmb/franz-go/pkg/kgo#Client.PurgeTopicsFromClient
		if err := s.receive(ctx, stage, settle); !errors.Is(err, kerr.UnknownTopicID) {
			return err
		}
	}
}

func (s *Subscription) receive(ctx context.Context, stage domain.DeliveryStage, settle func(ctx context.Context, delivery domain.Delivery) error) error {
	connected, disconnect := context.WithCancel(context.WithoutCancel(ctx))
	defer disconnect()

	client, err := kgo.NewClient(append(s.optionsOf(stage), kgo.WithContext(connected))...)
	if err != nil {
		return err
	}
	defer closeCommitted(ctx, client, disconnect)

	for {
		fetches := client.PollFetches(ctx)
		if err := ctx.Err(); err != nil {
			return err
		}

		if err := reportFailures(ctx, fetches); err != nil {
			return err
		}

		for _, record := range inTimestampOrder(fetches) {
			if err := s.process(ctx, stage, record, settle); err != nil {
				return err
			}

			client.MarkCommitRecords(record)
		}
	}
}

func inTimestampOrder(fetches kgo.Fetches) []*kgo.Record {
	var partitions [][]*kgo.Record

	fetches.EachPartition(func(partition kgo.FetchTopicPartition) {
		if len(partition.Records) > 0 {
			partitions = append(partitions, partition.Records)
		}
	})

	ordered := make([]*kgo.Record, 0, fetches.NumRecords())

	for len(partitions) > 0 {
		earliest := 0

		for candidate := range partitions {
			if partitions[candidate][0].Timestamp.Before(partitions[earliest][0].Timestamp) {
				earliest = candidate
			}
		}

		ordered = append(ordered, partitions[earliest][0])

		if partitions[earliest] = partitions[earliest][1:]; len(partitions[earliest]) == 0 {
			partitions = slices.Delete(partitions, earliest, earliest+1)
		}
	}

	return ordered
}

func reportFailures(ctx context.Context, fetches kgo.Fetches) error {
	var recreated error

	fetches.EachError(func(topic string, partition int32, err error) {
		slog.WarnContext(ctx, "match events not fetched", slog.String("topic", topic), slog.Int("partition", int(partition)), slog.Any("error", err))

		if errors.Is(err, kerr.UnknownTopicID) {
			recreated = err
		}
	})

	return recreated
}

func (s *Subscription) process(ctx context.Context, stage domain.DeliveryStage, record *kgo.Record, settle func(ctx context.Context, delivery domain.Delivery) error) (err error) {
	ctx, span := startProcessing(ctx, record)
	defer func() { endSpan(span, err) }()

	delivery := domain.Delivery{Message: domain.MatchEventMessage{
		Key: string(record.Key), Index: headerCarrier{record: record}.Get(IndexHeader), Value: record.Value, PublishedAt: publishedAt(record),
	}}
	if stage != domain.FirstDelivery {
		delivery.FailedAt = record.Timestamp.UTC()
	}

	var event domain.MatchEvent
	if err := s.schema.Decode(record.Value, &event); err == nil {
		delivery.Event = &event
	}

	return settle(ctx, delivery)
}

func closeCommitted(ctx context.Context, client *kgo.Client, disconnect context.CancelFunc) {
	ctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), finalCommitTimeout)
	defer cancel()

	if err := client.CommitMarkedOffsets(ctx); err != nil {
		slog.WarnContext(ctx, "last offsets not committed, their events will come again", slog.Any("error", err))
	}

	_ = client.LeaveGroupContext(ctx)

	// Close waits for the broker to take the last offsets, without a deadline, unless the context of the client is done:
	// https://pkg.go.dev/github.com/twmb/franz-go/pkg/kgo#Client.Close
	disconnect()
	client.Close()
}
