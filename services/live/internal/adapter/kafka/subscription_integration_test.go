// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package kafka_test

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"strings"
	"testing"
	"time"

	"github.com/twmb/franz-go/pkg/kadm"
	"github.com/twmb/franz-go/pkg/kgo"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/propagation"
	sdktrace "go.opentelemetry.io/otel/sdk/trace"
	"go.opentelemetry.io/otel/sdk/trace/tracetest"
	"go.opentelemetry.io/otel/trace"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/clock"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

var spans = tracetest.NewSpanRecorder()

func TestMain(m *testing.M) {
	otel.SetTracerProvider(sdktrace.NewTracerProvider(sdktrace.WithSpanProcessor(spans)))
	otel.SetTextMapPropagator(propagation.TraceContext{})
	m.Run()
}

func TestSubscription(t *testing.T) {
	t.Parallel()

	broker := startBroker(t)
	publisher := newPublisher(t, broker.address)

	subscription, err := kafka.NewSubscription(matchEventSchema, broker.address)
	if err != nil {
		t.Fatal(err)
	}

	t.Run("is a MatchEventSubscription", func(t *testing.T) {
		testsupport.MatchEventSubscriptionContract(t, testsupport.SubscriptionOnBroker{
			Subscription: subscription,
			Clock:        clock.System{},
			Publisher:    publisher,
			PublishMalformed: func(t *testing.T, replay domain.ReplayID) {
				t.Helper()
				broker.publishMalformed(t, replay)
			},
			ReplayApartFrom: replayApartFrom,
			Stop:            broker.pause,
			Start:           broker.unpause,
		})
	})

	t.Run("commits nothing past a message outside the schema, and goes on once the topic no longer keeps it", func(t *testing.T) {
		broker.deleteRecords(t, nil)

		logged := &syncBuffer{}
		previous := slog.Default()

		slog.SetDefault(slog.New(slog.NewTextHandler(logged, nil)))
		t.Cleanup(func() { slog.SetDefault(previous) })

		const held domain.ReplayID = "ae4f5061-7283-4940-95c6-d7e8f90a1b2c"

		apart := replayApartFrom(t, held)
		indexes, others := receiveIndexes(t, subscription, held, apart)

		publish(t, publisher, eventOf(held, 1))
		malformed := broker.publishMalformed(t, held)
		publish(t, publisher, eventOf(held, 2))
		publish(t, publisher, eventOf(apart, 1))
		expectIndex(t, indexes, 1)
		expectIndex(t, others, 1)

		testsupport.Eventually(t, recoveryDeadline, func(ctx context.Context) error {
			return broker.expectCommitted(ctx, malformed.Partition, malformed.Offset)
		})
		testsupport.Eventually(t, recoveryDeadline, func(context.Context) error {
			if seen := strings.Count(logged.String(), "its partition waits for it"); seen < 2 {
				return fmt.Errorf("the message was refused %d times, want it read again", seen)
			}

			return nil
		})

		if err := broker.expectCommitted(t.Context(), malformed.Partition, malformed.Offset); err != nil {
			t.Error(err)
		}

		if log := logged.String(); strings.Contains(log, string(held)) {
			t.Errorf("the log has the id of the Replay: %s", log)
		}

		if len(indexes) > 0 {
			t.Errorf("received the event %d past the message outside the schema", <-indexes)
		}

		broker.deleteRecords(t, malformed)
		expectIndex(t, indexes, 2)
	})

	t.Run("settles an event in the trace it was published in", func(t *testing.T) {
		replay := domain.ReplayID("8c2d3e4f-5061-4728-93a4-b5c6d7e8f90a")
		ctx, publishing := otel.Tracer("test").Start(t.Context(), "replay")

		if err := publisher.Publish(ctx, eventOf(replay, 1)); err != nil {
			t.Fatal(err)
		}

		publishing.End()

		receiving, stop := context.WithTimeout(t.Context(), readDeadline)
		defer stop()

		var settledIn trace.SpanContext

		err := subscription.Receive(receiving, func(ctx context.Context, published domain.Publication) error {
			if published.Event.Replay == replay {
				settledIn = trace.SpanContextFromContext(ctx)

				stop()
			}

			return nil
		})
		if !errors.Is(err, context.Canceled) {
			t.Fatalf("Receive() = %v, want the event and then %v", err, context.Canceled)
		}

		produced, consumed := spanOf(t, publishing, trace.SpanKindProducer), spanOf(t, publishing, trace.SpanKindConsumer)
		if consumed.SpanContext().SpanID() != settledIn.SpanID() || consumed.Parent().SpanID() != produced.SpanContext().SpanID() {
			t.Errorf("settled in %v under %v, want in the consumer span under the producer span %v",
				settledIn.SpanID(), consumed.Parent().SpanID(), produced.SpanContext().SpanID())
		}
	})

	t.Run("goes on once the topic is deleted and created again", func(t *testing.T) {
		replay := domain.ReplayID("9d3e4f50-6172-4839-84b5-c6d7e8f90a1b")
		indexes, _ := receiveIndexes(t, subscription, replay, "")

		publish(t, publisher, eventOf(replay, 1))
		expectIndex(t, indexes, 1)

		broker.deleteTopic(t)
		publish(t, publisher, eventOf(replay, 2))
		expectIndex(t, indexes, 2)
	})
}

func TestAMessageOutsideTheSchemaLeavesWithTheRetentionThoughNewerEventsFollowIt(t *testing.T) {
	t.Parallel()

	const held domain.ReplayID = "cf607283-94a5-4b62-97e8-f90a1b2c3d4e"

	broker := startBroker(t)
	publisher := newPublisher(t, broker.address)

	subscription, err := kafka.NewSubscription(matchEventSchema, broker.address)
	if err != nil {
		t.Fatal(err)
	}

	publish(t, publisher, eventOf(replayApartFrom(t, held), 1))

	old := malformedOf(held)
	old.Timestamp = time.Now().Add(-25 * time.Hour)
	broker.produce(t, old)
	publish(t, publisher, eventOf(held, 1))

	indexes, _ := receiveIndexes(t, subscription, held, "")
	expectIndex(t, indexes, 1)
}

func receiveIndexes(t *testing.T, subscription *kafka.Subscription, one, other domain.ReplayID) (<-chan int, <-chan int) {
	t.Helper()

	indexes := map[domain.ReplayID]chan int{one: make(chan int, 100), other: make(chan int, 100)}
	ctx, stop := context.WithCancel(t.Context())
	ended := make(chan struct{})

	go func() {
		defer close(ended)

		_ = subscription.Receive(ctx, func(_ context.Context, published domain.Publication) error {
			if received, wanted := indexes[published.Event.Replay]; wanted {
				received <- published.Event.Index
			}

			return nil
		})
	}()

	t.Cleanup(func() {
		stop()
		<-ended
	})

	return indexes[one], indexes[other]
}

func replayApartFrom(t *testing.T, replay domain.ReplayID) domain.ReplayID {
	t.Helper()

	partitionOf := func(id domain.ReplayID) int {
		return kgo.StickyKeyPartitioner(nil).ForTopic(kafka.MatchEventsTopic).Partition(&kgo.Record{Key: []byte(id)}, 3)
	}

	for number := range 100 {
		if apart := domain.ReplayID(fmt.Sprintf("bf506172-8394-4a51-86d7-e8f90a1b%04d", number)); partitionOf(apart) != partitionOf(replay) {
			return apart
		}
	}

	t.Fatal("every Replay goes to the same partition")

	return ""
}

func (b *broker) publishMalformed(t *testing.T, replay domain.ReplayID) *kgo.Record {
	t.Helper()

	return b.produce(t, malformedOf(replay))
}

func malformedOf(replay domain.ReplayID) *kgo.Record {
	return &kgo.Record{Topic: kafka.MatchEventsTopic, Key: []byte(replay), Value: []byte(`{"replay": "` + replay + `"}`)}
}

func (b *broker) produce(t *testing.T, record *kgo.Record) *kgo.Record {
	t.Helper()

	produced := b.client.ProduceSync(t.Context(), record)
	if err := produced.FirstErr(); err != nil {
		t.Fatalf("publish a malformed message: %v", err)
	}

	return produced[0].Record
}

func (b *broker) deleteRecords(t *testing.T, through *kgo.Record) {
	t.Helper()

	offsets := kadm.Offsets{}

	if through != nil {
		offsets.AddOffset(through.Topic, through.Partition, through.Offset+1, through.LeaderEpoch)
	} else {
		ends, err := b.admin.ListEndOffsets(t.Context(), kafka.MatchEventsTopic)
		if err != nil {
			t.Fatalf("list the end offsets: %v", err)
		}

		offsets = ends.Offsets()
	}

	deleted, err := b.admin.DeleteRecords(t.Context(), offsets)
	if err != nil || deleted.Error() != nil {
		t.Fatalf("delete records: %v", errors.Join(err, deleted.Error()))
	}
}

func (b *broker) expectCommitted(ctx context.Context, partition int32, want int64) error {
	committed, err := b.admin.FetchOffsets(ctx, "live-match-event-store")
	if err != nil {
		return err
	}

	if got, found := committed.Lookup(kafka.MatchEventsTopic, partition); !found || got.At != want {
		return fmt.Errorf("the offset committed is %d, want %d, the one of the message outside the schema", got.At, want)
	}

	return nil
}

func expectIndex(t *testing.T, indexes <-chan int, want int) {
	t.Helper()

	select {
	case got := <-indexes:
		if got != want {
			t.Fatalf("received the event %d, want %d", got, want)
		}
	case <-time.After(recoveryDeadline):
		t.Fatalf("the event %d was not received within %v", want, recoveryDeadline)
	}
}

func spanOf(t *testing.T, root trace.Span, kind trace.SpanKind) sdktrace.ReadOnlySpan {
	t.Helper()

	for _, span := range spans.Ended() {
		if span.SpanContext().TraceID() == root.SpanContext().TraceID() && span.SpanKind() == kind {
			return span
		}
	}

	t.Fatalf("the trace %v has no %v span", root.SpanContext().TraceID(), kind)

	return nil
}
