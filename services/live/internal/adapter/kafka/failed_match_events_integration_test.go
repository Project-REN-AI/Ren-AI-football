// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package kafka_test

import (
	"bytes"
	"context"
	"errors"
	"slices"
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/twmb/franz-go/pkg/kgo"
	"go.opentelemetry.io/otel"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestFailedMatchEvents(t *testing.T) {
	t.Parallel()

	broker := startBroker(t)
	publisher := newPublisher(t, broker.address)
	retries, deadLetters := publisher.RetryQueue(), publisher.DeadLetterQueue()
	subscription := newSubscription(t, broker)

	t.Run("the retry topics are a RetryQueue", func(t *testing.T) {
		testsupport.RetryQueueContract(t, testsupport.RetryQueueOnBroker{
			Retries: retries,
			Sent: func(t *testing.T, stage domain.DeliveryStage, key string) []domain.FailedMatchEvent {
				t.Helper()

				return broker.failed(t, "live.match.events."+stage.String(), key)
			},
			Stop:  broker.pause,
			Start: broker.unpause,
		})
	})

	t.Run("the dead letters topic is a DeadLetterQueue", func(t *testing.T) {
		testsupport.DeadLetterQueueContract(t, testsupport.DeadLetterQueueOnBroker{
			DeadLetters: deadLetters,
			Sent: func(t *testing.T, key string) []domain.FailedMatchEvent {
				t.Helper()

				return broker.failed(t, kafka.DeadLettersTopic, key)
			},
			Stop:  broker.pause,
			Start: broker.unpause,
		})
	})

	t.Run("each topic has its configs, and closes its segments before they expire", func(t *testing.T) {
		publish(t, publisher, eventOf(replayID, 1))

		for _, topic := range []string{
			"live.match.events", "live.match.events.retry-1s", "live.match.events.retry-10s", "live.match.events.retry-60s", "live.match.events.dead-letters",
		} {
			broker.expectTopic(t, topic)

			if segment, retention := broker.config(t, topic, "segment.ms"), broker.config(t, topic, "retention.ms"); segment > retention {
				t.Errorf("%s keeps a segment open for %d ms and a message for %d ms", topic, segment, retention)
			}
		}
	})

	t.Run("a message carries why it failed and the trace it was published in, up to the dead letters", func(t *testing.T) {
		replay := replaysApart(t, 1)[0]

		ctx, publishing := otel.Tracer("test").Start(t.Context(), "replay")
		defer publishing.End()

		if err := publisher.Publish(ctx, eventOf(replay, 1)); err != nil {
			t.Fatal(testsupport.WithCause(err))
		}

		settleOne(t, subscription, domain.FirstDelivery, replay, func(ctx context.Context, delivery domain.Delivery) error {
			return retries.Send(ctx, domain.FirstRetry, domain.NewFailedMatchEvent(delivery.Message, domain.FirstDelivery, domain.CauseUnexpected, time.Now()))
		})
		settleOne(t, subscription, domain.FirstRetry, replay, func(ctx context.Context, delivery domain.Delivery) error {
			return deadLetters.Send(ctx, domain.NewFailedMatchEvent(delivery.Message, domain.LastRetry, domain.CauseDependencyUnavailable, time.Now()))
		})

		publishedAt := strconv.FormatInt(broker.messages(t, kafka.MatchEventsTopic, string(replay))[0].Timestamp.UnixMilli(), 10)

		for topic, want := range map[string]map[string]string{
			"live.match.events.retry-1s": {"index": "1", "failure-cause": "unexpected", "attempts": "1", "published-at": publishedAt},
			kafka.DeadLettersTopic:       {"index": "1", "failure-cause": "dependency-unavailable", "attempts": "4", "published-at": publishedAt},
		} {
			messages := broker.messages(t, topic, string(replay))
			if len(messages) != 1 {
				t.Fatalf("%s has %d messages, want 1", topic, len(messages))
			}

			headers := messages[0].Headers
			if len(headers) != len(want)+1 {
				t.Errorf("headers in %s = %v, want %v and a traceparent", topic, headers, want)
			}

			for name, value := range want {
				if got := header(messages[0], name); got != value {
					t.Errorf("header %s in %s = %q, want %q", name, topic, got, value)
				}
			}

			if got, trace := header(messages[0], "traceparent"), publishing.SpanContext().TraceID().String(); !strings.Contains(got, trace) {
				t.Errorf("traceparent in %s = %q, want the trace %s", topic, got, trace)
			}
		}
	})

	t.Run("a message as large as the main topic takes without compression fits the dead letters", func(t *testing.T) {
		const size = 1_040_000

		replay := replaysApart(t, 1)[0]
		value := make([]byte, size)

		random := testsupport.Rand(t)
		for position := range value {
			value[position] = byte(random.Uint32())
		}

		large, err := kgo.NewClient(kgo.SeedBrokers(broker.address), kgo.ProducerBatchMaxBytes(size+1000), kgo.ProducerBatchCompression(kgo.NoCompression()))
		if err != nil {
			t.Fatal(err)
		}
		defer large.Close()

		if err := large.ProduceSync(t.Context(), &kgo.Record{Topic: kafka.MatchEventsTopic, Key: []byte(replay), Value: value}).FirstErr(); err != nil {
			t.Fatal(err)
		}

		settleOne(t, subscription, domain.FirstDelivery, replay, func(ctx context.Context, delivery domain.Delivery) error {
			if delivery.Event != nil {
				t.Errorf("received the event %+v, want none", delivery.Event)
			}

			return testsupport.WithCause(deadLetters.Send(ctx, domain.NewFailedMatchEvent(delivery.Message, domain.FirstDelivery, domain.CauseOutsideSchema, time.Now())))
		})

		if got := broker.failed(t, kafka.DeadLettersTopic, string(replay)); len(got) != 1 || !bytes.Equal(got[0].Message.Value, value) {
			t.Errorf("the dead letters have %d messages, want the large one as it was", len(got))
		}

		for _, header := range broker.messages(t, kafka.DeadLettersTopic, string(replay))[0].Headers {
			if header.Key == "index" {
				t.Errorf("the message has the index %q, which it was published without", header.Value)
			}
		}
	})

	t.Run("the dead letters take messages again once their topic is gone", func(t *testing.T) {
		broker.deleteTopic(t, kafka.DeadLettersTopic)

		failed := domain.NewFailedMatchEvent(domain.MatchEventMessage{Key: "gone", Value: []byte("{")}, domain.FirstDelivery, domain.CauseOutsideSchema, time.Now())

		testsupport.Eventually(t, recoveryDeadline, func(ctx context.Context) error {
			ctx, cancel := context.WithTimeout(ctx, publishTimeout)
			defer cancel()

			return testsupport.WithCause(deadLetters.Send(ctx, failed))
		})

		broker.expectTopic(t, kafka.DeadLettersTopic)

		if got := broker.failed(t, kafka.DeadLettersTopic, "gone"); len(got) == 0 {
			t.Error("the dead letters have no message, want the one sent")
		}
	})
}

func settleOne(t *testing.T, subscription *kafka.Subscription, stage domain.DeliveryStage, replay domain.ReplayID, settle func(ctx context.Context, delivery domain.Delivery) error) {
	t.Helper()

	ctx, stop := context.WithTimeout(t.Context(), recoveryDeadline)
	defer stop()

	err := subscription.Receive(ctx, stage, func(ctx context.Context, delivery domain.Delivery) error {
		if delivery.Message.Key != string(replay) {
			return nil
		}

		defer stop()

		return settle(ctx, delivery)
	})
	if !errors.Is(err, context.Canceled) {
		t.Fatalf("Receive() at %v = %v, want the message settled and then %v", stage, err, context.Canceled)
	}
}

func header(record *kgo.Record, name string) string {
	position := slices.IndexFunc(record.Headers, func(header kgo.RecordHeader) bool { return header.Key == name })
	if position < 0 {
		return ""
	}

	return string(record.Headers[position].Value)
}

func (b *broker) failed(t *testing.T, topic, key string) []domain.FailedMatchEvent {
	t.Helper()

	var failed []domain.FailedMatchEvent

	for _, message := range b.messages(t, topic, key) {
		attempts, err := strconv.Atoi(header(message, "attempts"))
		if err != nil {
			t.Fatalf("attempts of a message in %s: %v", topic, err)
		}

		publishedAt, err := strconv.ParseInt(header(message, "published-at"), 10, 64)
		if err != nil {
			t.Fatalf("published-at of a message in %s: %v", topic, err)
		}

		failed = append(failed, domain.FailedMatchEvent{
			Message:  domain.MatchEventMessage{Key: string(message.Key), Index: header(message, "index"), Value: message.Value, PublishedAt: time.UnixMilli(publishedAt).UTC()},
			Cause:    domain.FailureCause(header(message, "failure-cause")),
			Attempts: attempts,
			FailedAt: message.Timestamp.UTC(),
		})
	}

	return failed
}

func (b *broker) config(t *testing.T, topic, name string) int {
	t.Helper()

	described, err := b.admin.DescribeTopicConfigs(t.Context(), topic)
	if err != nil {
		t.Fatal(err)
	}

	for _, config := range described[0].Configs {
		if config.Key == name {
			value, err := strconv.Atoi(config.MaybeValue())
			if err != nil {
				t.Fatalf("%s of %s: %v", name, topic, err)
			}

			return value
		}
	}

	t.Fatalf("%s has no config %s", topic, name)

	return 0
}
