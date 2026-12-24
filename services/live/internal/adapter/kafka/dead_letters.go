// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka

import (
	"context"
	"errors"
	"slices"
	"time"

	"github.com/twmb/franz-go/pkg/kadm"
	"github.com/twmb/franz-go/pkg/kerr"
	"github.com/twmb/franz-go/pkg/kgo"
	"go.opentelemetry.io/otel"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	pollTimeout  = time.Second
	stallTimeout = 10 * time.Second

	// The listing of a topic that does not exist has only this partition:
	// https://pkg.go.dev/github.com/twmb/franz-go/pkg/kadm#Client.ListStartOffsets
	absentTopicPartition = -1
)

var errDeadLettersGone = errors.New("the topic of the dead letters is gone")

// DeadLetterQueue is a domain.DeadLetterQueue over the topic DeadLettersTopic,
// which it creates on first Send. It is safe for concurrent use.
type DeadLetterQueue struct {
	client *kgo.Client
	sender *sender
}

// DeadLetterQueue returns a DeadLetterQueue on the connections of p, which Close
// of p releases.
func (p *Publisher) DeadLetterQueue() *DeadLetterQueue {
	return &DeadLetterQueue{client: p.client, sender: newSender(p.client, DeadLettersTopic, failedMatchEventsConfigs())}
}

// Send returns nil once every in-sync replica of the topic has the message, which
// carries the W3C trace context and is dated by its FailedAt.
func (q *DeadLetterQueue) Send(ctx context.Context, failed domain.FailedMatchEvent) error {
	return q.sender.send(ctx, failedRecord(failed))
}

// Read hands over the messages between the first and the last offset of each
// partition when it was called. A topic that does not exist has none, but one that
// goes away during the Read makes it fail. It gives up after 10 seconds without a
// new message, not counting the time each takes.
func (q *DeadLetterQueue) Read(ctx context.Context, each func(ctx context.Context, failed domain.FailedMatchEvent) error) error {
	connected, disconnect := context.WithCancel(ctx)

	client, err := kgo.NewClient(slices.Concat(q.client.Opts(), []kgo.Opt{
		kgo.ConsumeResetOffset(kgo.NewOffset().AtStart()),
		kgo.WithContext(connected),
	})...)
	if err != nil {
		disconnect()

		return err
	}

	defer client.Close()
	defer disconnect()

	reading, err := startDeadLetterReading(ctx, client)
	if err != nil {
		return domain.DependencyUnavailable(err)
	}

	for len(reading.ends) > 0 {
		records, err := reading.next(ctx)
		if err != nil {
			return domain.DependencyUnavailable(err)
		}

		for _, record := range records {
			if err := each(otel.GetTextMapPropagator().Extract(ctx, headerCarrier{record: record}), failedMatchEventOf(record)); err != nil {
				return err
			}
		}
	}

	return nil
}

type deadLetterReading struct {
	client *kgo.Client
	admin  *kadm.Client
	ends   map[int32]int64
}

func startDeadLetterReading(ctx context.Context, client *kgo.Client) (*deadLetterReading, error) {
	ctx, cancel := context.WithTimeout(ctx, stallTimeout)
	defer cancel()

	admin := kadm.NewClient(client)

	starts, err := deadLetterOffsets(ctx, admin.ListStartOffsets)
	if err != nil {
		return nil, err
	}

	ends, err := deadLetterOffsets(ctx, admin.ListEndOffsets)
	if err != nil {
		return nil, err
	}

	from := map[int32]kgo.Offset{}

	for partition, end := range ends {
		if start, listed := starts[partition]; listed && start < end {
			from[partition] = kgo.NewOffset().At(start)
		} else {
			delete(ends, partition)
		}
	}

	client.AddConsumePartitions(map[string]map[int32]kgo.Offset{DeadLettersTopic: from})

	return &deadLetterReading{client: client, admin: admin, ends: ends}, nil
}

func (r *deadLetterReading) next(ctx context.Context) ([]*kgo.Record, error) {
	ctx, cancel := context.WithTimeout(ctx, stallTimeout)
	defer cancel()

	for {
		records, err := r.poll(ctx)
		if err != nil || len(records) > 0 {
			return records, err
		}

		if err := r.finishExpired(ctx); err != nil || len(r.ends) == 0 {
			return nil, err
		}
	}
}

func (r *deadLetterReading) poll(ctx context.Context) ([]*kgo.Record, error) {
	ctx, cancel := context.WithTimeout(ctx, pollTimeout)
	defer cancel()

	fetches := r.client.PollFetches(ctx)
	if err := fetches.Err(); err != nil && !errors.Is(err, ctx.Err()) {
		return nil, err
	}

	var wanted []*kgo.Record

	for record := range fetches.RecordsAll() {
		end, unfinished := r.ends[record.Partition]
		if unfinished && record.Offset < end {
			wanted = append(wanted, record)
		}

		if unfinished && record.Offset >= end-1 {
			r.finish(record.Partition)
		}
	}

	return wanted, nil
}

func (r *deadLetterReading) finishExpired(ctx context.Context) error {
	starts, err := deadLetterOffsets(ctx, r.admin.ListStartOffsets)
	if err != nil {
		return err
	}

	for partition, end := range r.ends {
		start, listed := starts[partition]
		if !listed {
			return errDeadLettersGone
		}

		if start >= end {
			r.finish(partition)
		}
	}

	return nil
}

func (r *deadLetterReading) finish(partition int32) {
	delete(r.ends, partition)
	r.client.RemoveConsumePartitions(map[string][]int32{DeadLettersTopic: {partition}})
}

func deadLetterOffsets(ctx context.Context, list func(ctx context.Context, topics ...string) (kadm.ListedOffsets, error)) (map[int32]int64, error) {
	listed, err := list(ctx, DeadLettersTopic)
	if err != nil {
		return nil, err
	}

	if absent, _ := listed.Lookup(DeadLettersTopic, absentTopicPartition); errors.Is(absent.Err, kerr.UnknownTopicOrPartition) {
		return nil, nil
	}

	if err := listed.Error(); err != nil {
		return nil, err
	}

	offsets := map[int32]int64{}
	for partition, offset := range listed[DeadLettersTopic] {
		offsets[partition] = offset.Offset
	}

	return offsets, nil
}
