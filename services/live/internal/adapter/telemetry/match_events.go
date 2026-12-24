// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry

import (
	"context"
	"time"

	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/metric"
	"go.opentelemetry.io/otel/trace"
)

const (
	consumedEventsMetric = "live.match.events.consumed"
	deliveryDelayMetric  = "live.match.events.delivery.duration"
	deliverySpan         = "deliver match event"
	outcomeKey           = attribute.Key("outcome")
)

var deliveryDelayBounds = []float64{0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1, 2.5, 5, 10, 30, 60, 120}

// ConsumedEvents returns what counts, by outcome, each MatchEvent the consumer
// settled, in the metric live.match.events.consumed.
func (t *Telemetry) ConsumedEvents() (func(ctx context.Context, outcome string), error) {
	counter, err := t.meterProvider.Meter("live").Int64Counter(consumedEventsMetric,
		metric.WithDescription("Match events the consumer settled, by outcome."), metric.WithUnit("{event}"))
	if err != nil {
		return nil, err
	}

	return func(ctx context.Context, outcome string) {
		counter.Add(ctx, 1, metric.WithAttributes(outcomeKey.String(outcome)))
	}, nil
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
