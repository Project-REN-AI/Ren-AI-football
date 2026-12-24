// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry

import (
	"context"
	"errors"

	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/metric"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	missingEventsMetric      = "live.match.events.missing"
	currentDivergencesMetric = "live.scoreboard.divergences.current"
	matchKey                 = attribute.Key("match")
)

// ObserveReconciliation exports how many events are missing and how many Replays of
// each Match diverge from its result. It calls missing and diverging at each export, so
// neither may block.
func (t *Telemetry) ObserveReconciliation(missing func() int, diverging func() map[domain.MatchID]int) error {
	meter := t.meterProvider.Meter("live")

	_, missingErr := meter.Int64ObservableGauge(missingEventsMetric,
		metric.WithDescription("Match events published a while ago and not stored yet."), metric.WithUnit("{event}"),
		metric.WithInt64Callback(func(_ context.Context, observer metric.Int64Observer) error {
			observer.Observe(int64(missing()))

			return nil
		}))

	_, divergingErr := meter.Int64ObservableGauge(currentDivergencesMetric,
		metric.WithDescription("Replays whose final scoreboard diverges from the result, by match."), metric.WithUnit("{replay}"),
		metric.WithInt64Callback(func(_ context.Context, observer metric.Int64Observer) error {
			for match, replays := range diverging() {
				observer.Observe(int64(replays), metric.WithAttributes(matchKey.String(string(match))))
			}

			return nil
		}))

	return errors.Join(missingErr, divergingErr)
}
