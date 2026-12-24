// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry_test

import (
	"context"
	"io"
	"maps"
	"net/http"
	"net/http/httptest"
	"slices"
	"strings"
	"sync"
	"testing"

	"go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp"
	"go.opentelemetry.io/otel/attribute"
	sdklog "go.opentelemetry.io/otel/sdk/log"
	sdkmetric "go.opentelemetry.io/otel/sdk/metric"
	"go.opentelemetry.io/otel/sdk/metric/metricdata"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/telemetry"
)

var lowCardinalityKeys = []attribute.Key{"url.scheme", "network.protocol.name", "network.protocol.version", "error.type"}

func TestRequestDurationIsRecordedByRouteTemplateNeverByRawPath(t *testing.T) {
	t.Parallel()

	reader := sdkmetric.NewManualReader()
	signals := setup(t, telemetry.WithMetricReader(reader))

	mux := http.NewServeMux()
	mux.HandleFunc("POST /teams/{id}", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusCreated)
		_, _ = w.Write([]byte("created"))
	})

	request := httptest.NewRequestWithContext(t.Context(), http.MethodPost, "/teams/42", strings.NewReader("lineup"))
	request.Host = "client-chosen.example:9999"
	signals.Instrument(mux).ServeHTTP(httptest.NewRecorder(), request)

	metrics := collect(t, reader)
	if names := scopeMetricNames(metrics, otelhttp.ScopeName); !slices.Equal(names, []string{"http.server.request.duration"}) {
		t.Errorf("otelhttp metrics = %v, want only http.server.request.duration", names)
	}

	points := histogramPoints(t, metrics, "http.server.request.duration")
	if len(points) != 1 {
		t.Fatalf("http.server.request.duration has %d data points, want 1", len(points))
	}

	attrs := points[0].Attributes
	want := map[attribute.Key]attribute.Value{
		"http.route":                attribute.StringValue("/teams/{id}"),
		"http.request.method":       attribute.StringValue("POST"),
		"http.response.status_code": attribute.Int64Value(http.StatusCreated),
	}
	for key, value := range want {
		if got, ok := attrs.Value(key); !ok || got != value {
			t.Errorf("%s = %v, want %v (attributes %v)", key, got.String(), value.String(), attrs.ToSlice())
		}
	}

	for _, kv := range attrs.ToSlice() {
		if _, expected := want[kv.Key]; !expected && !slices.Contains(lowCardinalityKeys, kv.Key) {
			t.Errorf("unexpected attribute %s = %q", kv.Key, kv.Value.String())
		}

		if value := kv.Value.String(); strings.Contains(value, "/teams/42") || strings.Contains(value, "client-chosen") {
			t.Errorf("attribute %s carries client input: %q", kv.Key, value)
		}
	}
}

func TestUnobservedPathsRecordNoRequestDuration(t *testing.T) {
	t.Parallel()

	reader := sdkmetric.NewManualReader()
	signals := setup(t, telemetry.WithMetricReader(reader))

	mux := http.NewServeMux()
	mux.HandleFunc("GET /livez", func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(http.StatusOK) })

	signals.Instrument(mux, "/livez").ServeHTTP(httptest.NewRecorder(), httptest.NewRequestWithContext(t.Context(), http.MethodGet, "/livez", nil))

	if names := scopeMetricNames(collect(t, reader), otelhttp.ScopeName); len(names) != 0 {
		t.Errorf("otelhttp metrics = %v after GET /livez, want none", names)
	}
}

func TestGoRuntimeMetricsAreRecorded(t *testing.T) {
	t.Parallel()

	reader := sdkmetric.NewManualReader()
	setup(t, telemetry.WithMetricReader(reader))

	names := metricNames(collect(t, reader))

	for _, name := range []string{"go.memory.used", "go.goroutine.count"} {
		if !slices.Contains(names, name) {
			t.Errorf("metric %q missing, got %v", name, names)
		}
	}
}

func TestMatchEventsAreCountedByWhatBecameOfThem(t *testing.T) {
	t.Parallel()

	reader := sdkmetric.NewManualReader()

	counters, err := setup(t, telemetry.WithMetricReader(reader)).MatchEvents()
	if err != nil {
		t.Fatal(err)
	}

	for name, tt := range map[string]struct {
		count     func(ctx context.Context, value string)
		attribute attribute.Key
	}{
		"live.match.events.consumed":      {counters.Consumed, "outcome"},
		"live.match.events.retried":       {counters.Retried, "topic"},
		"live.match.events.dead.lettered": {counters.DeadLettered, "cause"},
	} {
		for _, value := range []string{"one", "other", "one"} {
			tt.count(t.Context(), value)
		}

		got := map[string]int64{}

		for _, scope := range collect(t, reader).ScopeMetrics {
			for _, m := range scope.Metrics {
				if sum, isSum := m.Data.(metricdata.Sum[int64]); isSum && m.Name == name {
					for _, point := range sum.DataPoints {
						value, _ := point.Attributes.Value(tt.attribute)
						got[value.AsString()] = point.Value
					}
				}
			}
		}

		if want := map[string]int64{"one": 2, "other": 1}; !maps.Equal(got, want) {
			t.Errorf("%s = %v, want %v", name, got, want)
		}
	}
}

func TestLogRecordsAreBridgedToTheLogExporter(t *testing.T) {
	t.Parallel()

	exporter := &memoryLogExporter{}
	signals := setup(t, telemetry.WithLogProcessor(sdklog.NewSimpleProcessor(exporter)))

	signals.Logger().InfoContext(t.Context(), "kickoff", "minute", 1)

	if bodies := exporter.bodies(); !slices.Contains(bodies, "kickoff") {
		t.Errorf("exported log bodies = %v, want one with %q", bodies, "kickoff")
	}
}

func setup(t *testing.T, options ...telemetry.Option) *telemetry.Telemetry {
	t.Helper()

	signals, err := telemetry.Setup(t.Context(), "live", io.Discard, options...)
	if err != nil {
		t.Fatalf("Setup: %v", err)
	}

	t.Cleanup(func() {
		if err := signals.Shutdown(context.WithoutCancel(t.Context())); err != nil {
			t.Errorf("Shutdown: %v", err)
		}
	})

	return signals
}

func collect(t *testing.T, reader sdkmetric.Reader) metricdata.ResourceMetrics {
	t.Helper()

	var metrics metricdata.ResourceMetrics
	if err := reader.Collect(t.Context(), &metrics); err != nil {
		t.Fatalf("Collect: %v", err)
	}

	return metrics
}

func metricNames(metrics metricdata.ResourceMetrics) []string {
	var names []string

	for _, scope := range metrics.ScopeMetrics {
		for _, m := range scope.Metrics {
			names = append(names, m.Name)
		}
	}

	return names
}

func scopeMetricNames(metrics metricdata.ResourceMetrics, scopeName string) []string {
	var names []string

	for _, scope := range metrics.ScopeMetrics {
		if scope.Scope.Name != scopeName {
			continue
		}

		for _, m := range scope.Metrics {
			names = append(names, m.Name)
		}
	}

	return names
}

func histogramPoints(t *testing.T, metrics metricdata.ResourceMetrics, name string) []metricdata.HistogramDataPoint[float64] {
	t.Helper()

	for _, scope := range metrics.ScopeMetrics {
		for _, m := range scope.Metrics {
			if m.Name != name {
				continue
			}

			histogram, ok := m.Data.(metricdata.Histogram[float64])
			if !ok {
				t.Fatalf("%s is %T, want a float64 histogram", name, m.Data)
			}

			return histogram.DataPoints
		}
	}

	t.Fatalf("metric %q missing, got %v", name, metricNames(metrics))

	return nil
}

type memoryLogExporter struct {
	mu      sync.Mutex
	records []sdklog.Record
}

func (e *memoryLogExporter) Export(_ context.Context, records []sdklog.Record) error {
	e.mu.Lock()
	defer e.mu.Unlock()

	for _, record := range records {
		e.records = append(e.records, record.Clone())
	}

	return nil
}

func (*memoryLogExporter) Shutdown(context.Context) error { return nil }

func (*memoryLogExporter) ForceFlush(context.Context) error { return nil }

func (e *memoryLogExporter) bodies() []string {
	e.mu.Lock()
	defer e.mu.Unlock()

	bodies := make([]string, 0, len(e.records))
	for _, record := range e.records {
		bodies = append(bodies, record.Body().AsString())
	}

	return bodies
}
