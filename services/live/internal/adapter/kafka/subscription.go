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

var errOutsideSchema = errors.New("the message is outside the schema of a match event")

// Subscription is a domain.MatchEventSubscription over the topic
// MatchEventsTopic, as the consumer group of the service. It waits for a topic
// that does not exist yet.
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
		kgo.ConsumerGroup(consumerGroup),
		kgo.ConsumeTopics(MatchEventsTopic),
		kgo.ConsumeResetOffset(kgo.NewOffset().AtStart()),
		kgo.SessionTimeout(sessionTimeout),
		kgo.HeartbeatInterval(heartbeatInterval),
		kgo.AutoCommitMarks(),
		kgo.AutoCommitInterval(commitInterval),
		kgo.MetadataMinAge(topicLookupInterval),
		kgo.WithLogger(defaultLogger{}),
	}
	if err := kgo.ValidateOpts(options...); err != nil {
		return nil, err
	}

	return &Subscription{options: options, schema: schema}, nil
}

// Receive commits the offset of a message only after settle returned nil for it
// and for every message before it in its partition. A message that settle refuses,
// or that the schema does not allow, holds its partition alone: it is read again
// from time to time, until it settles or the topic no longer keeps it.
func (s *Subscription) Receive(ctx context.Context, settle func(ctx context.Context, published domain.Publication) error) error {
	for {
		// A client never goes on by itself with a topic deleted and created again:
		// https://pkg.go.dev/github.com/twmb/franz-go/pkg/kgo#Client.PurgeTopicsFromClient
		if err := s.receive(ctx, settle); !errors.Is(err, kerr.UnknownTopicID) {
			return err
		}
	}
}

func (s *Subscription) receive(ctx context.Context, settle func(ctx context.Context, published domain.Publication) error) error {
	connected, disconnect := context.WithCancel(context.WithoutCancel(ctx))
	defer disconnect()

	client, err := kgo.NewClient(append(slices.Clone(s.options), kgo.WithContext(connected))...)
	if err != nil {
		return err
	}
	defer closeCommitted(ctx, client, disconnect)

	held := heldPartitions{client: client, records: map[int32]*kgo.Record{}}

	for {
		fetches := held.poll(ctx)
		if err := ctx.Err(); err != nil {
			return err
		}

		if err := reportFailures(ctx, fetches); err != nil {
			return err
		}

		for _, record := range fetches.Records() {
			if held.has(record.Partition) {
				continue
			}

			err := s.process(ctx, record, settle)
			if err != nil && ctx.Err() != nil {
				return ctx.Err()
			}

			if err != nil {
				slog.ErrorContext(ctx, "match event not settled, its partition waits for it",
					slog.Int("partition", int(record.Partition)), slog.Int64("offset", record.Offset), slog.Any("error", err))
				held.hold(record)

				continue
			}

			client.MarkCommitRecords(record)
		}
	}
}

func reportFailures(ctx context.Context, fetches kgo.Fetches) error {
	var recreated error

	fetches.EachError(func(_ string, partition int32, err error) {
		slog.WarnContext(ctx, "match events not fetched", slog.Int("partition", int(partition)), slog.Any("error", err))

		if errors.Is(err, kerr.UnknownTopicID) {
			recreated = err
		}
	})

	return recreated
}

func (s *Subscription) process(ctx context.Context, record *kgo.Record, settle func(ctx context.Context, published domain.Publication) error) (err error) {
	ctx, span := startProcessing(ctx, record)
	defer func() { endSpan(span, err) }()

	var event domain.MatchEvent
	if err := s.schema.Decode(record.Value, &event); err != nil {
		return errOutsideSchema
	}

	return settle(ctx, domain.Publication{Event: event, At: record.Timestamp.UTC()})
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
