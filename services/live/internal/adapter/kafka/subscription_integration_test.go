// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package kafka_test

import (
	"context"
	"errors"
	"fmt"
	"maps"
	"slices"
	"strconv"
	"sync/atomic"
	"testing"
	"time"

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

var (
	spans       = tracetest.NewSpanRecorder()
	replaysMade atomic.Int64
)

func TestMain(m *testing.M) {
	otel.SetTracerProvider(sdktrace.NewTracerProvider(sdktrace.WithSpanProcessor(spans)))
	otel.SetTextMapPropagator(propagation.TraceContext{})
	m.Run()
}

func TestSubscription(t *testing.T) {
	t.Parallel()

	broker := startBroker(t)
	publisher := newPublisher(t, broker.address)
	retries := publisher.RetryQueue()
	subscription := newSubscription(t, broker)

	t.Run("is a MatchEventSubscription", func(t *testing.T) {
		testsupport.MatchEventSubscriptionContract(t, testsupport.SubscriptionOnBroker{
			Subscription:   subscription,
			Clock:          clock.System{},
			Publisher:      publisher,
			Retries:        retries,
			PublishMessage: broker.publishMessage,
			Stop:           broker.pause,
			Start:          broker.unpause,
		})
	})

	t.Run("commits the offset of a message only once it is settled", func(t *testing.T) {
		replay := replaysApart(t, 1)[0]
		publish(t, publisher, eventOf(replay, 1))
		publish(t, publisher, eventOf(replay, 2))

		stuck := receive(t, subscription, domain.FirstDelivery, func(ctx context.Context, delivery domain.Delivery) error {
			if delivery.Message.Key == string(replay) && delivery.Event.Index == 2 {
				<-ctx.Done()

				return ctx.Err()
			}

			return nil
		})
		stuck.expect(t, replay, 1)
		stuck.expect(t, replay, 2)

		messages := broker.messages(t, kafka.MatchEventsTopic, string(replay))
		last := messages[len(messages)-1]

		testsupport.Eventually(t, recoveryDeadline, func(ctx context.Context) error {
			return broker.expectCommitted(ctx, last.Partition, last.Offset)
		})
		stuck.end()

		if err := broker.expectCommitted(t.Context(), last.Partition, last.Offset); err != nil {
			t.Error(err)
		}

		settling := receive(t, subscription, domain.FirstDelivery, nil)
		settling.expect(t, replay, 2)
		settling.end()

		if err := broker.expectCommitted(t.Context(), last.Partition, last.Offset+1); err != nil {
			t.Error(err)
		}
	})

	t.Run("delivers the retries of every partition in the order they failed, and those of one partition as they were kept", func(t *testing.T) {
		replays := replaysApart(t, 3)
		failedAt := time.Now()

		for position, replay := range replays {
			retry(t, retries, domain.LastRetry, eventOf(replay, position+10), failedAt)
		}

		committing := receive(t, subscription, domain.LastRetry, nil)
		for committed := map[int]bool{}; !committed[10] || !committed[11] || !committed[12]; {
			committed[committing.next(t).Event.Index] = true
		}

		committing.end()

		for _, sent := range []struct {
			replay domain.ReplayID
			index  int
			after  time.Duration
		}{{replays[0], 1, 3 * time.Second}, {replays[0], 2, time.Second}, {replays[1], 3, 2 * time.Second}} {
			retry(t, retries, domain.LastRetry, eventOf(sent.replay, sent.index), failedAt.Add(sent.after))
		}

		receiving := receive(t, subscription, domain.LastRetry, nil)
		for _, want := range []int{3, 1, 2} {
			receiving.expect(t, "", want)
		}
	})

	t.Run("leaves partitions to another member of the group while a message waits in settle", func(t *testing.T) {
		replays := replaysApart(t, 3)
		for position, replay := range replays {
			retry(t, retries, domain.SecondRetry, eventOf(replay, position+1), time.Now())
		}

		release := make(chan struct{})
		waiting := receive(t, subscription, domain.SecondRetry, func(ctx context.Context, _ domain.Delivery) error {
			select {
			case <-release:
				return nil
			case <-ctx.Done():
				return ctx.Err()
			}
		})
		received := map[int]bool{waiting.next(t).Event.Index: true}

		joining := receive(t, subscription, domain.SecondRetry, nil)
		received[joining.next(t).Event.Index] = true

		if len(waiting.received) > 0 {
			t.Error("the first member went on past the message that waits")
		}

		joining.end()
		close(release)

		for len(received) < len(replays) {
			received[waiting.next(t).Event.Index] = true
		}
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

		err := subscription.Receive(receiving, domain.FirstDelivery, func(ctx context.Context, delivery domain.Delivery) error {
			if delivery.Message.Key == string(replay) {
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

	for _, stage := range []domain.DeliveryStage{domain.FirstDelivery, domain.FirstRetry} {
		t.Run("goes on at "+stage.String()+" once the topic is deleted and created again", func(t *testing.T) {
			replay := replaysApart(t, 1)[0]
			topic, keep := kafka.MatchEventsTopic, func(index int) { publish(t, publisher, eventOf(replay, index)) }

			if stage != domain.FirstDelivery {
				topic, keep = "live.match.events.retry-1s", func(index int) { retry(t, retries, stage, eventOf(replay, index), time.Now()) }
			}

			receiving := receive(t, subscription, stage, nil)

			keep(11)
			receiving.expect(t, replay, 11)
			broker.deleteTopic(t, topic)
			keep(12)
			receiving.expect(t, replay, 12)
		})
	}
}

func newSubscription(t *testing.T, broker *broker) *kafka.Subscription {
	t.Helper()

	subscription, err := kafka.NewSubscription(matchEventSchema, broker.address)
	if err != nil {
		t.Fatal(err)
	}

	return subscription
}

func retry(t *testing.T, retries *kafka.RetryQueue, stage domain.DeliveryStage, event domain.MatchEvent, failedAt time.Time) {
	t.Helper()

	record, err := kafka.Record(event)
	if err != nil {
		t.Fatal(err)
	}

	message := domain.MatchEventMessage{Key: string(record.Key), Index: strconv.Itoa(event.Index), Value: record.Value}
	failed := domain.NewFailedMatchEvent(message, domain.FirstDelivery, domain.CauseDependencyUnavailable, failedAt)

	testsupport.Eventually(t, recoveryDeadline, func(ctx context.Context) error {
		ctx, cancel := context.WithTimeout(ctx, publishTimeout)
		defer cancel()

		return testsupport.WithCause(retries.Send(ctx, stage, failed))
	})
}

type receiving struct {
	received chan domain.Delivery
	end      func()
}

func receive(t *testing.T, subscription *kafka.Subscription, stage domain.DeliveryStage, settle func(ctx context.Context, delivery domain.Delivery) error) receiving {
	t.Helper()

	ctx, stop := context.WithCancel(t.Context())
	received, ended := make(chan domain.Delivery, 1000), make(chan struct{})

	go func() {
		defer close(ended)

		_ = subscription.Receive(ctx, stage, func(ctx context.Context, delivery domain.Delivery) error {
			received <- delivery

			if settle == nil {
				return nil
			}

			return settle(ctx, delivery)
		})
	}()

	end := func() {
		stop()
		<-ended
	}
	t.Cleanup(end)

	return receiving{received: received, end: end}
}

func (r receiving) next(t *testing.T) domain.Delivery {
	t.Helper()

	select {
	case delivery := <-r.received:
		return delivery
	case <-time.After(recoveryDeadline):
		t.Fatalf("nothing was received within %v", recoveryDeadline)

		return domain.Delivery{}
	}
}

func (r receiving) expect(t *testing.T, replay domain.ReplayID, want int) {
	t.Helper()

	for {
		delivery := r.next(t)
		if replay != "" && delivery.Message.Key != string(replay) {
			continue
		}

		if delivery.Event == nil || delivery.Event.Index != want {
			t.Fatalf("received %+v, want the event %d", delivery, want)
		}

		return
	}
}

func replaysApart(t *testing.T, count int) []domain.ReplayID {
	t.Helper()

	byPartition := map[int]domain.ReplayID{}
	for range 100 {
		id := domain.ReplayID(fmt.Sprintf("bf506172-8394-4a51-86d7-%012d", replaysMade.Add(1)))
		byPartition[kgo.StickyKeyPartitioner(nil).ForTopic(kafka.MatchEventsTopic).Partition(&kgo.Record{Key: []byte(id)}, 3)] = id
	}

	return slices.Collect(maps.Values(byPartition))[:count]
}

func (b *broker) publishMessage(ctx context.Context, message domain.MatchEventMessage) error {
	return b.client.ProduceSync(ctx, &kgo.Record{
		Topic: kafka.MatchEventsTopic, Key: []byte(message.Key), Value: message.Value,
		Headers: []kgo.RecordHeader{{Key: kafka.IndexHeader, Value: []byte(message.Index)}},
	}).FirstErr()
}

func (b *broker) expectCommitted(ctx context.Context, partition int32, want int64) error {
	committed, err := b.admin.FetchOffsets(ctx, "live-match-event-store")
	if err != nil {
		return err
	}

	if got, found := committed.Lookup(kafka.MatchEventsTopic, partition); !found || got.At != want {
		return fmt.Errorf("the offset committed is %d, want %d", got.At, want)
	}

	return nil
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
