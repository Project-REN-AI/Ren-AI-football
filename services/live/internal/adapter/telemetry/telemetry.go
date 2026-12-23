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

	"go.opentelemetry.io/contrib/instrumentation/runtime"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/exporters/otlp/otlplog/otlploghttp"
	"go.opentelemetry.io/otel/exporters/otlp/otlpmetric/otlpmetrichttp"
	"go.opentelemetry.io/otel/exporters/otlp/otlptrace/otlptracehttp"
	"go.opentelemetry.io/otel/propagation"
	sdklog "go.opentelemetry.io/otel/sdk/log"
	sdkmetric "go.opentelemetry.io/otel/sdk/metric"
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
	meterProvider  *sdkmetric.MeterProvider
	loggerProvider *sdklog.LoggerProvider
	propagator     propagation.TextMapPropagator
	logger         *slog.Logger
}

// Option adds a destination for a signal besides the OTLP exporters.
type Option func(*options)

type options struct {
	metricReaders []sdkmetric.Reader
	logProcessors []sdklog.Processor
}

// WithMetricReader adds reader to the meter provider, so the HTTP and Go
// runtime metrics can be read without an OTLP endpoint.
func WithMetricReader(reader sdkmetric.Reader) Option {
	return func(o *options) { o.metricReaders = append(o.metricReaders, reader) }
}

// WithLogProcessor adds processor to the logger provider, so the records the
// Logger bridges can be read without an OTLP endpoint.
func WithLogProcessor(processor sdklog.Processor) Option {
	return func(o *options) { o.logProcessors = append(o.logProcessors, processor) }
}

// Setup builds the tracer, meter and logger providers for serviceName, which
// OTEL_SERVICE_NAME overrides, registers them and the W3C propagator as the
// OpenTelemetry globals, starts the Go runtime metrics, and builds a Logger
// that writes one JSON line per record to stdout and bridges every record to
// the logger provider. Callers must call Shutdown when done.
func Setup(ctx context.Context, serviceName string, stdout io.Writer, opts ...Option) (*Telemetry, error) {
	var extra options
	for _, opt := range opts {
		opt(&extra)
	}

	res, err := resource.New(ctx,
		resource.WithTelemetrySDK(),
		resource.WithAttributes(semconv.ServiceName(serviceName)),
		resource.WithFromEnv(),
	)
	if err != nil {
		return nil, fmt.Errorf("telemetry resource from OTEL_RESOURCE_ATTRIBUTES=%q: %w", os.Getenv("OTEL_RESOURCE_ATTRIBUTES"), err)
	}

	traceOptions, err := traceProviderOptions(ctx, res)
	if err != nil {
		return nil, err
	}

	metricOptions, err := meterProviderOptions(ctx, res, extra.metricReaders)
	if err != nil {
		return nil, err
	}

	logOptions, err := loggerProviderOptions(ctx, res, extra.logProcessors)
	if err != nil {
		return nil, err
	}

	telemetry := &Telemetry{
		resource:       res,
		tracerProvider: sdktrace.NewTracerProvider(traceOptions...),
		meterProvider:  sdkmetric.NewMeterProvider(metricOptions...),
		loggerProvider: sdklog.NewLoggerProvider(logOptions...),
		propagator:     propagation.NewCompositeTextMapPropagator(propagation.TraceContext{}, propagation.Baggage{}),
	}
	telemetry.logger = newLogger(stdout, serviceNameOf(res, serviceName), telemetry.loggerProvider)

	if err := runtime.Start(runtime.WithMeterProvider(telemetry.meterProvider)); err != nil {
		return nil, errors.Join(fmt.Errorf("runtime metrics: %w", err), telemetry.Shutdown(ctx))
	}

	otel.SetTracerProvider(telemetry.tracerProvider)
	otel.SetMeterProvider(telemetry.meterProvider)
	otel.SetLoggerProvider(telemetry.loggerProvider)
	otel.SetTextMapPropagator(telemetry.propagator)

	return telemetry, nil
}

func traceProviderOptions(ctx context.Context, res *resource.Resource) ([]sdktrace.TracerProviderOption, error) {
	providerOptions := []sdktrace.TracerProviderOption{sdktrace.WithResource(res)}

	if exportsOverOTLP("TRACES") {
		exporter, err := otlptracehttp.New(ctx)
		if err != nil {
			return nil, fmt.Errorf("trace exporter: %w", err)
		}

		providerOptions = append(providerOptions, sdktrace.WithBatcher(exporter))
	}

	return providerOptions, nil
}

func meterProviderOptions(ctx context.Context, res *resource.Resource, readers []sdkmetric.Reader) ([]sdkmetric.Option, error) {
	providerOptions := []sdkmetric.Option{sdkmetric.WithResource(res), sdkmetric.WithView(httpServerMetricsView())}

	if exportsOverOTLP("METRICS") {
		exporter, err := otlpmetrichttp.New(ctx)
		if err != nil {
			return nil, fmt.Errorf("metric exporter: %w", err)
		}

		providerOptions = append(providerOptions, sdkmetric.WithReader(sdkmetric.NewPeriodicReader(exporter)))
	}

	for _, reader := range readers {
		providerOptions = append(providerOptions, sdkmetric.WithReader(reader))
	}

	return providerOptions, nil
}

func loggerProviderOptions(ctx context.Context, res *resource.Resource, processors []sdklog.Processor) ([]sdklog.LoggerProviderOption, error) {
	providerOptions := []sdklog.LoggerProviderOption{sdklog.WithResource(res)}

	if exportsOverOTLP("LOGS") {
		exporter, err := otlploghttp.New(ctx)
		if err != nil {
			return nil, fmt.Errorf("log exporter: %w", err)
		}

		providerOptions = append(providerOptions, sdklog.WithProcessor(sdklog.NewBatchProcessor(exporter)))
	}

	for _, processor := range processors {
		providerOptions = append(providerOptions, sdklog.WithProcessor(processor))
	}

	return providerOptions, nil
}

// Logger returns the service logger: JSON lines on stdout, correlated with
// the active span, and bridged to the logger provider.
func (t *Telemetry) Logger() *slog.Logger {
	return t.logger
}

// Shutdown flushes and stops every provider.
func (t *Telemetry) Shutdown(ctx context.Context) error {
	return errors.Join(t.tracerProvider.Shutdown(ctx), t.meterProvider.Shutdown(ctx), t.loggerProvider.Shutdown(ctx))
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
