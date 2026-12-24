// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry

import (
	"context"
	"errors"
	"time"

	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/metric"
	"go.opentelemetry.io/otel/trace"
)

const (
	consumedEventsMetric     = "live.match.events.consumed"
	retriedEventsMetric      = "live.match.events.retried"
	deadLetteredEventsMetric = "live.match.events.dead.lettered"
	deliveryDelayMetric      = "live.match.events.delivery.duration"
	deliverySpan             = "deliver match event"
)

var deliveryDelayBounds = []float64{0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1, 2.5, 5, 10, 30, 60, 120}

// MatchEventCounters count what became of the MatchEvents the consumer received.
type MatchEventCounters struct {
	// Consumed counts, by outcome, the events settled.
	Consumed func(ctx context.Context, outcome string)
	// Retried counts, by the topic they wait in, the events that failed.
	Retried func(ctx context.Context, topic string)
	// DeadLettered counts, by cause, the messages given up.
	DeadLettered func(ctx context.Context, cause string)
}

// MatchEvents returns the MatchEventCounters of the service.
func (t *Telemetry) MatchEvents() (MatchEventCounters, error) {
	consumed, consumedErr := t.countEvents(consumedEventsMetric, "Match events the consumer settled, by outcome.", "outcome")
	retried, retriedErr := t.countEvents(retriedEventsMetric, "Match events that failed and wait in a retry topic, by topic.", "topic")
	deadLettered, deadLetteredErr := t.countEvents(deadLetteredEventsMetric, "Messages sent to the dead letters, by cause.", "cause")

	return MatchEventCounters{Consumed: consumed, Retried: retried, DeadLettered: deadLettered}, errors.Join(consumedErr, retriedErr, deadLetteredErr)
}

func (t *Telemetry) countEvents(name, description string, key attribute.Key) (func(ctx context.Context, value string), error) {
	counter, err := t.meterProvider.Meter("live").Int64Counter(name, metric.WithDescription(description), metric.WithUnit("{event}"))
	if err != nil {
		return nil, err
	}

	return func(ctx context.Context, value string) { counter.Add(ctx, 1, metric.WithAttributes(key.String(value))) }, nil
}

// DeliveredEvents returns what records how long after its publication a MatchEvent
// reached a viewer, in the metric live.match.events.delivery.duration and in a span
// of the trace of its ctx.
func (t *Telemetry) DeliveredEvents() (func(ctx context.Context, publishedAt, deliveredAt time.Time), error) {
	delay, err := t.meterProvider.Meter("live").Float64Histogram(deliveryDelayMetric,
		metric.WithDescription("Time from the publication of a match event to its delivery to one viewer."), metric.WithUnit("s"),
		metric.WithExplicitBucketBoundaries(deliveryDelayBounds...))
	if err != nil {
		return nil, err
	}

	tracer := t.tracerProvider.Tracer("live")

	return func(ctx context.Context, publishedAt, deliveredAt time.Time) {
		ctx, span := tracer.Start(ctx, deliverySpan, trace.WithTimestamp(publishedAt))
		defer span.End(trace.WithTimestamp(deliveredAt))

		delay.Record(ctx, max(0, deliveredAt.Sub(publishedAt)).Seconds())
	}, nil
}
