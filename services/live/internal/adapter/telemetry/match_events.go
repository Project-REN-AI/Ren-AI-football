// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry

import (
	"context"

	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/metric"
)

const (
	consumedEventsMetric = "live.match.events.consumed"
	outcomeKey           = attribute.Key("outcome")
)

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
