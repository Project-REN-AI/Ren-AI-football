// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"context"
	"encoding/hex"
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
	collectortrace "go.opentelemetry.io/proto/otlp/collector/trace/v1"
	metrics "go.opentelemetry.io/proto/otlp/metrics/v1"
	trace "go.opentelemetry.io/proto/otlp/trace/v1"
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

			svc, err := app.New(t.Context(), io.Discard, fakePorts(testsupport.NewFakeReadinessCheck()), settings)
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

	svc, err := app.New(t.Context(), io.Discard, ports, settings)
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

func TestTheDelayUntilADeliveryAndItsSpanAreExportedEvenWithABrowserThatDoesNotAnswer(t *testing.T) {
	collector := &otlpCollector{}
	receiver := httptest.NewServer(collector)
	t.Cleanup(receiver.Close)
	t.Setenv("OTEL_EXPORTER_OTLP_ENDPOINT", receiver.URL)

	stage := newStage(t)
	stage.keep(t)
	stage.publish(t, quiet(1))

	viewer := watch(t, stage.server, keptReplay, "")
	viewer.expect(t, "EVENT 1 0-0")

	stage.events.during("storing", func() { stage.clock.Advance(1500 * time.Millisecond) })

	stage.publish(t, quiet(2))
	viewer.expect(t, "EVENT 2 0-0")
	openSilently(t, stage.server, keptReplay)

	if err := stage.service.Shutdown(context.WithoutCancel(t.Context())); err != nil {
		t.Fatalf("shutdown: %v", err)
	}

	if count, sum := collector.deliveryDelay(t); count != 1 || sum != 1.5 {
		t.Errorf("exported %d deliveries that took %v s, want only the live one, that took 1.5 s", count, sum)
	}

	delivered := slices.DeleteFunc(collector.spans(t), func(span *trace.Span) bool { return span.GetName() != "deliver match event" })
	if len(delivered) != 1 || time.Duration(delivered[0].GetEndTimeUnixNano()-delivered[0].GetStartTimeUnixNano()) != 1500*time.Millisecond {
		t.Fatalf("exported the deliveries %v, want one span of 1.5 s", delivered)
	}

	if traceID := hex.EncodeToString(delivered[0].GetTraceId()); traceID != knownTraceID {
		t.Errorf("the delivery is in the trace %s, want that of the event, %s", traceID, knownTraceID)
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

	counts := map[string]int64{}

	for _, metric := range c.metrics(t, "live.match.events.consumed") {
		for _, point := range metric.GetSum().GetDataPoints() {
			counts[point.GetAttributes()[0].GetValue().GetStringValue()] = point.GetAsInt()
		}
	}

	return counts
}

func (c *otlpCollector) deliveryDelay(t *testing.T) (count uint64, sum float64) {
	t.Helper()

	for _, metric := range c.metrics(t, "live.match.events.delivery.duration") {
		for _, point := range metric.GetHistogram().GetDataPoints() {
			count += point.GetCount()
			sum += point.GetSum()
		}
	}

	return count, sum
}

func (c *otlpCollector) metrics(t *testing.T, name string) []*metrics.Metric {
	t.Helper()

	c.mu.Lock()
	defer c.mu.Unlock()

	var (
		exported collectormetrics.ExportMetricsServiceRequest
		named    []*metrics.Metric
	)

	if err := proto.Unmarshal([]byte(c.bodies["/v1/metrics"]), &exported); err != nil {
		t.Fatalf("read the exported metrics: %v", err)
	}

	for _, resource := range exported.GetResourceMetrics() {
		for _, scope := range resource.GetScopeMetrics() {
			for _, metric := range scope.GetMetrics() {
				if metric.GetName() == name {
					named = append(named, metric)
				}
			}
		}
	}

	return named
}

func (c *otlpCollector) spans(t *testing.T) []*trace.Span {
	t.Helper()

	c.mu.Lock()
	defer c.mu.Unlock()

	var (
		exported collectortrace.ExportTraceServiceRequest
		spans    []*trace.Span
	)

	if err := proto.Unmarshal([]byte(c.bodies["/v1/traces"]), &exported); err != nil {
		t.Fatalf("read the exported traces: %v", err)
	}

	for _, resource := range exported.GetResourceSpans() {
		for _, scope := range resource.GetScopeSpans() {
			spans = append(spans, scope.GetSpans()...)
		}
	}

	return spans
}
