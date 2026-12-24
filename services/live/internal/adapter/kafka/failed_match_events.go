// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka

import (
	"context"
	"strconv"
	"time"

	"github.com/twmb/franz-go/pkg/kgo"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	// FailureCauseHeader is the header of a failed message that holds its domain.FailureCause.
	FailureCauseHeader = "failure-cause"
	// AttemptsHeader is the header of a failed message that holds how many times it was tried, in decimal.
	AttemptsHeader = "attempts"
	// PublishedAtHeader is the header of a failed message that holds when it was first published, in decimal milliseconds since the Unix epoch.
	PublishedAtHeader = "published-at"
)

// RetryQueue is a domain.RetryQueue over one topic for each stage it takes, which
// it creates on first use. It is safe for concurrent use.
type RetryQueue struct {
	senders map[domain.DeliveryStage]*sender
}

// RetryQueue returns a RetryQueue on the connections of p, which Close of p
// releases.
func (p *Publisher) RetryQueue() *RetryQueue {
	senders := map[domain.DeliveryStage]*sender{}
	for _, stage := range domain.DeliveryStages()[1:] {
		senders[stage] = newSender(p.client, topicOf(stage), failedMatchEventsConfigs())
	}

	return &RetryQueue{senders: senders}
}

// Send returns nil once every in-sync replica of the topic of stage has the
// message, which carries the W3C trace context and is dated by its FailedAt.
func (q *RetryQueue) Send(ctx context.Context, stage domain.DeliveryStage, failed domain.FailedMatchEvent) error {
	return q.senders[stage].send(ctx, failedRecord(failed))
}

// DeadLetterQueue is a domain.DeadLetterQueue over the topic DeadLettersTopic,
// which it creates on first use. It is safe for concurrent use.
type DeadLetterQueue struct {
	sender *sender
}

// DeadLetterQueue returns a DeadLetterQueue on the connections of p, which Close
// of p releases.
func (p *Publisher) DeadLetterQueue() *DeadLetterQueue {
	return &DeadLetterQueue{sender: newSender(p.client, DeadLettersTopic, failedMatchEventsConfigs())}
}

// Send returns nil once every in-sync replica of the topic has the message, which
// carries the W3C trace context and is dated by its FailedAt.
func (q *DeadLetterQueue) Send(ctx context.Context, failed domain.FailedMatchEvent) error {
	return q.sender.send(ctx, failedRecord(failed))
}

func failedRecord(failed domain.FailedMatchEvent) *kgo.Record {
	record := &kgo.Record{Value: failed.Message.Value, Timestamp: failed.FailedAt}
	if failed.Message.Key != "" {
		record.Key = []byte(failed.Message.Key)
	}

	if failed.Message.Index != "" {
		record.Headers = append(record.Headers, kgo.RecordHeader{Key: IndexHeader, Value: []byte(failed.Message.Index)})
	}

	record.Headers = append(record.Headers,
		kgo.RecordHeader{Key: FailureCauseHeader, Value: []byte(failed.Cause)},
		kgo.RecordHeader{Key: AttemptsHeader, Value: []byte(strconv.Itoa(failed.Attempts))},
		kgo.RecordHeader{Key: PublishedAtHeader, Value: []byte(strconv.FormatInt(failed.Message.PublishedAt.UnixMilli(), 10))})

	return record
}

func publishedAt(record *kgo.Record) time.Time {
	milliseconds, err := strconv.ParseInt(headerCarrier{record: record}.Get(PublishedAtHeader), 10, 64)
	if err != nil {
		return record.Timestamp.UTC()
	}

	return time.UnixMilli(milliseconds).UTC()
}
