// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"context"
	"fmt"
	"io"
	"maps"
	"net/http"
	"net/http/httptest"
	"slices"
	"strings"
	"sync"
	"testing"
	"time"

	collectormetrics "go.opentelemetry.io/proto/otlp/collector/metrics/v1"
	"google.golang.org/protobuf/proto"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestSignalsAreExportedToTheOTLPEndpointUnlessTurnedOff(t *testing.T) {
	cases := []struct {
		name        string
		environment map[string]string
		want        []string
	}{
		{name: "every signal", want: []string{"/v1/logs", "/v1/metrics", "/v1/traces"}},
		{name: "one signal off", environment: map[string]string{"OTEL_METRICS_EXPORTER": "none"}, want: []string{"/v1/logs", "/v1/traces"}},
		{name: "SDK off", environment: map[string]string{"OTEL_SDK_DISABLED": "true"}},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			collector := &otlpCollector{}
			receiver := httptest.NewServer(collector)
			t.Cleanup(receiver.Close)

			t.Setenv("OTEL_EXPORTER_OTLP_ENDPOINT", receiver.URL)

			for name, value := range tc.environment {
				t.Setenv(name, value)
			}

			svc, err := app.New(t.Context(), io.Discard, fakePorts(testsupport.NewFakeReadinessCheck()), access)
			if err != nil {
				t.Fatalf("app.New: %v", err)
			}

			svc.Handler.ServeHTTP(httptest.NewRecorder(), httptest.NewRequestWithContext(t.Context(), http.MethodGet, "/matches", nil))

			if err := svc.Shutdown(context.WithoutCancel(t.Context())); err != nil {
				t.Fatalf("shutdown: %v", err)
			}

			if got := collector.paths(); !slices.Equal(got, tc.want) {
				t.Errorf("the OTLP endpoint received %q, want %q", got, tc.want)
			}
		})
	}
}

func TestTheEventsStoredAndRepeatedAreCountedInTheExportedMetrics(t *testing.T) {
	collector := &otlpCollector{}
	receiver := httptest.NewServer(collector)
	t.Cleanup(receiver.Close)
	t.Setenv("OTEL_EXPORTER_OTLP_ENDPOINT", receiver.URL)

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	publisher := testsupport.NewFakeMatchEventPublisher(clock)
	subscription := testsupport.NewFakeMatchEventSubscription(publisher)
	replays := testsupport.NewFakeReplayStore(clock)

	ports := fakePorts(testsupport.NewFakeReadinessCheck())
	ports.Clock, ports.Replays, ports.Publisher, ports.Subscription = clock, replays, publisher, subscription

	kept := domain.Replay{ID: "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9", State: domain.ReplayCompleted, ExpiresAt: clock.Now().Add(time.Hour)}
	if err := replays.Create(t.Context(), kept); err != nil {
		t.Fatal(err)
	}

	svc, err := app.New(t.Context(), io.Discard, ports, access)
	if err != nil {
		t.Fatalf("app.New: %v", err)
	}

	for _, index := range []int{1, 2, 1} {
		if err := publisher.Publish(t.Context(), domain.MatchEvent{Replay: kept.ID, Index: index}); err != nil {
			t.Fatal(err)
		}
	}

	testsupport.Eventually(t, replayTimeout, func(context.Context) error {
		if unsettled := subscription.Unsettled(); unsettled > 0 {
			return fmt.Errorf("%d events are not settled", unsettled)
		}

		return nil
	})

	if err := svc.Shutdown(context.WithoutCancel(t.Context())); err != nil {
		t.Fatalf("shutdown: %v", err)
	}

	if got, want := collector.consumedEvents(t), map[string]int64{"stored": 2, "repeated": 1}; !maps.Equal(got, want) {
		t.Errorf("exported live.match.events.consumed = %v, want %v", got, want)
	}
}

type otlpCollector struct {
	mu     sync.Mutex
	bodies map[string]string
}

func (c *otlpCollector) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	body, err := io.ReadAll(r.Body)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)

		return
	}

	c.mu.Lock()
	defer c.mu.Unlock()

	if c.bodies == nil {
		c.bodies = map[string]string{}
	}

	c.bodies[r.URL.Path] += string(body)

	w.Header().Set("Content-Type", "application/x-protobuf")
	w.WriteHeader(http.StatusOK)
}

func (c *otlpCollector) paths() []string {
	c.mu.Lock()
	defer c.mu.Unlock()

	return slices.Sorted(maps.Keys(c.bodies))
}

func (c *otlpCollector) received() string {
	c.mu.Lock()
	defer c.mu.Unlock()

	return strings.Join(slices.Collect(maps.Values(c.bodies)), "")
}

func (c *otlpCollector) consumedEvents(t *testing.T) map[string]int64 {
	t.Helper()

	c.mu.Lock()
	defer c.mu.Unlock()

	var exported collectormetrics.ExportMetricsServiceRequest
	if err := proto.Unmarshal([]byte(c.bodies["/v1/metrics"]), &exported); err != nil {
		t.Fatalf("read the exported metrics: %v", err)
	}

	counts := map[string]int64{}

	for _, resource := range exported.GetResourceMetrics() {
		for _, scope := range resource.GetScopeMetrics() {
			for _, metric := range scope.GetMetrics() {
				if metric.GetName() != "live.match.events.consumed" {
					continue
				}

				for _, point := range metric.GetSum().GetDataPoints() {
					counts[point.GetAttributes()[0].GetValue().GetStringValue()] = point.GetAsInt()
				}
			}
		}
	}

	return counts
}
