// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"os"
	"strings"

	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/exporters/otlp/otlplog/otlploghttp"
	"go.opentelemetry.io/otel/exporters/otlp/otlptrace/otlptracehttp"
	"go.opentelemetry.io/otel/propagation"
	sdklog "go.opentelemetry.io/otel/sdk/log"
	"go.opentelemetry.io/otel/sdk/resource"
	sdktrace "go.opentelemetry.io/otel/sdk/trace"
	semconv "go.opentelemetry.io/otel/semconv/v1.43.0"
)

// Telemetry is the composition point of a service's OpenTelemetry signals.
// Its providers are configured only by the standard OTEL_* variables; a
// signal is exported over OTLP/HTTP only when an OTLP endpoint is set for it,
// and everything else works without one.
type Telemetry struct {
	resource       *resource.Resource
	tracerProvider *sdktrace.TracerProvider
	loggerProvider *sdklog.LoggerProvider
	propagator     propagation.TextMapPropagator
	logger         *slog.Logger
}

// Setup builds the tracer and logger providers for serviceName, which
// OTEL_SERVICE_NAME overrides, registers them and the W3C propagator as the
// OpenTelemetry globals, and builds a Logger that writes one JSON line per
// record to stdout and bridges every record to the logger provider.
// Callers must call Shutdown when done.
func Setup(ctx context.Context, serviceName string, stdout io.Writer) (*Telemetry, error) {
	res, err := resource.New(ctx,
		resource.WithTelemetrySDK(),
		resource.WithAttributes(semconv.ServiceName(serviceName)),
		resource.WithFromEnv(),
	)
	if err != nil {
		return nil, fmt.Errorf("telemetry resource: %w", err)
	}

	traceOptions := []sdktrace.TracerProviderOption{sdktrace.WithResource(res)}
	logOptions := []sdklog.LoggerProviderOption{sdklog.WithResource(res)}

	if exportsOverOTLP("TRACES") {
		exporter, err := otlptracehttp.New(ctx)
		if err != nil {
			return nil, fmt.Errorf("trace exporter: %w", err)
		}

		traceOptions = append(traceOptions, sdktrace.WithBatcher(exporter))
	}

	if exportsOverOTLP("LOGS") {
		exporter, err := otlploghttp.New(ctx)
		if err != nil {
			return nil, fmt.Errorf("log exporter: %w", err)
		}

		logOptions = append(logOptions, sdklog.WithProcessor(sdklog.NewBatchProcessor(exporter)))
	}

	telemetry := &Telemetry{
		resource:       res,
		tracerProvider: sdktrace.NewTracerProvider(traceOptions...),
		loggerProvider: sdklog.NewLoggerProvider(logOptions...),
		propagator:     propagation.NewCompositeTextMapPropagator(propagation.TraceContext{}, propagation.Baggage{}),
	}
	telemetry.logger = newLogger(stdout, serviceNameOf(res, serviceName), telemetry.loggerProvider)

	otel.SetTracerProvider(telemetry.tracerProvider)
	otel.SetLoggerProvider(telemetry.loggerProvider)
	otel.SetTextMapPropagator(telemetry.propagator)

	return telemetry, nil
}

// Logger returns the service logger: JSON lines on stdout, correlated with
// the active span, and bridged to the logger provider.
func (t *Telemetry) Logger() *slog.Logger {
	return t.logger
}

// Shutdown flushes and stops every provider.
func (t *Telemetry) Shutdown(ctx context.Context) error {
	return errors.Join(t.tracerProvider.Shutdown(ctx), t.loggerProvider.Shutdown(ctx))
}

func exportsOverOTLP(signal string) bool {
	if strings.EqualFold(os.Getenv("OTEL_SDK_DISABLED"), "true") {
		return false
	}

	if strings.EqualFold(os.Getenv("OTEL_"+signal+"_EXPORTER"), "none") {
		return false
	}

	return os.Getenv("OTEL_EXPORTER_OTLP_ENDPOINT") != "" ||
		os.Getenv("OTEL_EXPORTER_OTLP_"+signal+"_ENDPOINT") != ""
}

func serviceNameOf(res *resource.Resource, fallback string) string {
	if value, ok := res.Set().Value(semconv.ServiceNameKey); ok {
		return value.AsString()
	}

	return fallback
}
