// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry

import (
	"context"

	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/metric"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	currentReplaysMetric = "live.replays.current.count"
	stateKey             = attribute.Key("state")
)

// ObserveReplays exports what count returns, how many Replays are in each state, in
// the metric live.replays.current.count. It calls count at each export, so count
// must not block; a state count leaves out is not exported.
func (t *Telemetry) ObserveReplays(count func() map[domain.ReplayState]int) error {
	_, err := t.meterProvider.Meter("live").Int64ObservableGauge(currentReplaysMetric,
		metric.WithDescription("Replays that did not expire, by state."), metric.WithUnit("{replay}"),
		metric.WithInt64Callback(func(_ context.Context, observer metric.Int64Observer) error {
			for state, replays := range count() {
				observer.Observe(int64(replays), metric.WithAttributes(stateKey.String(string(state))))
			}

			return nil
		}))

	return err
}
