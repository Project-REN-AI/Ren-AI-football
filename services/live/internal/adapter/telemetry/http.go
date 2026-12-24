// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry

import (
	"log/slog"
	"net/http"
	"slices"
	"time"

	"go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/propagation"
	sdkmetric "go.opentelemetry.io/otel/sdk/metric"
	sdktrace "go.opentelemetry.io/otel/sdk/trace"
	semconv "go.opentelemetry.io/otel/semconv/v1.43.0"
)

const httpServerRequestDuration = "http.server.request.duration"

var httpServerMetricKeys = []attribute.Key{
	semconv.HTTPRequestMethodKey,
	semconv.HTTPRouteKey,
	semconv.HTTPResponseStatusCodeKey,
	semconv.ErrorTypeKey,
	semconv.URLSchemeKey,
	semconv.NetworkProtocolNameKey,
	semconv.NetworkProtocolVersionKey,
}

func httpServerMetricsView() sdkmetric.View {
	return func(instrument sdkmetric.Instrument) (sdkmetric.Stream, bool) {
		if instrument.Scope.Name != otelhttp.ScopeName {
			return sdkmetric.Stream{}, false
		}

		if instrument.Name != httpServerRequestDuration {
			return sdkmetric.Stream{Aggregation: sdkmetric.AggregationDrop{}}, true
		}

		return sdkmetric.Stream{
			Name:            instrument.Name,
			Description:     instrument.Description,
			Unit:            instrument.Unit,
			AttributeFilter: attribute.NewAllowKeysFilter(httpServerMetricKeys...),
		}, true
	}
}

// Instrument wraps handler with one server span per request, continuing a
// W3C traceparent when one arrives, one http.server.request.duration
// measurement by method, route template and status, never by raw path, and
// one access log line per request. Requests whose path is exactly one of
// unobservedPaths get none of these, only a trace id for the Problems and the
// log lines they cause.
// The access log never carries the request body or any header.
func (t *Telemetry) Instrument(handler http.Handler, unobservedPaths ...string) http.Handler {
	instrumented := otelhttp.NewHandler(
		accessLog(t.logger, handler),
		"",
		otelhttp.WithTracerProvider(t.tracerProvider),
		otelhttp.WithMeterProvider(t.meterProvider),
		otelhttp.WithPropagators(t.propagator),
		otelhttp.WithSpanNameFormatter(spanName),
	)

	unexported := sdktrace.NewTracerProvider(sdktrace.WithSampler(sdktrace.NeverSample())).Tracer("")

	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if slices.Contains(unobservedPaths, r.URL.Path) {
			ctx, span := unexported.Start(t.propagator.Extract(r.Context(), propagation.HeaderCarrier(r.Header)), r.Method)
			defer span.End()

			handler.ServeHTTP(w, r.WithContext(ctx))

			return
		}

		instrumented.ServeHTTP(w, r)
	})
}

func spanName(_ string, r *http.Request) string {
	if r.Pattern != "" {
		return r.Pattern
	}

	return r.Method
}

func accessLog(logger *slog.Logger, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		started := time.Now()
		recorder := &statusRecorder{ResponseWriter: w, status: http.StatusOK}

		next.ServeHTTP(recorder, r)

		attrs := []slog.Attr{
			slog.String("http.request.method", r.Method),
			slog.Int("http.response.status_code", recorder.status),
			slog.Float64("duration_ms", float64(time.Since(started).Microseconds())/1000),
		}
		if r.Pattern != "" {
			attrs = append(attrs, slog.String("http.route", r.Pattern))
		}

		logger.LogAttrs(r.Context(), slog.LevelInfo, "http request", attrs...)
	})
}

type statusRecorder struct {
	http.ResponseWriter

	status      int
	wroteHeader bool
}

func (r *statusRecorder) WriteHeader(status int) {
	if !r.wroteHeader && (status >= http.StatusOK || status == http.StatusSwitchingProtocols) {
		r.status = status
		r.wroteHeader = true
	}

	r.ResponseWriter.WriteHeader(status)
}

func (r *statusRecorder) Write(body []byte) (int, error) {
	r.wroteHeader = true

	return r.ResponseWriter.Write(body)
}

func (r *statusRecorder) Unwrap() http.ResponseWriter {
	return r.ResponseWriter
}
