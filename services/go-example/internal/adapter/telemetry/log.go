// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry

import (
	"context"
	"io"
	"log/slog"
	"slices"
	"time"

	"go.opentelemetry.io/contrib/bridges/otelslog"
	"go.opentelemetry.io/otel/log"
	"go.opentelemetry.io/otel/trace"
)

const (
	timestampKey = "timestamp"
	messageKey   = "message"
	serviceKey   = "service"
	traceIDKey   = "trace_id"
	spanIDKey    = "span_id"
)

// NewStdoutLogger returns a Logger that writes one JSON line per record to
// stdout with timestamp, level, message, service and, inside a span,
// trace_id and span_id. It is for the moments Setup has not given a Logger.
func NewStdoutLogger(stdout io.Writer, serviceName string) *slog.Logger {
	return slog.New(newStdoutHandler(stdout, serviceName))
}

func newLogger(stdout io.Writer, serviceName string, provider log.LoggerProvider) *slog.Logger {
	bridgeHandler := otelslog.NewHandler(serviceName, otelslog.WithLoggerProvider(provider))

	return slog.New(slog.NewMultiHandler(newStdoutHandler(stdout, serviceName), bridgeHandler))
}

func newStdoutHandler(stdout io.Writer, serviceName string) slog.Handler {
	jsonHandler := slog.NewJSONHandler(stdout, &slog.HandlerOptions{ReplaceAttr: renameToLogModel})

	return traceCorrelatingHandler{root: jsonHandler.WithAttrs([]slog.Attr{slog.String(serviceKey, serviceName)})}
}

func renameToLogModel(groups []string, attr slog.Attr) slog.Attr {
	if len(groups) > 0 {
		return attr
	}

	switch attr.Key {
	case slog.TimeKey:
		return slog.String(timestampKey, attr.Value.Time().UTC().Format(time.RFC3339Nano))
	case slog.MessageKey:
		return slog.Attr{Key: messageKey, Value: attr.Value}
	default:
		return attr
	}
}

type traceCorrelatingHandler struct {
	root     slog.Handler
	derivers []func(slog.Handler) slog.Handler
}

func (h traceCorrelatingHandler) Enabled(ctx context.Context, level slog.Level) bool {
	return h.root.Enabled(ctx, level)
}

func (h traceCorrelatingHandler) Handle(ctx context.Context, record slog.Record) error {
	handler := h.root

	if spanContext := trace.SpanContextFromContext(ctx); spanContext.IsValid() {
		handler = handler.WithAttrs([]slog.Attr{
			slog.String(traceIDKey, spanContext.TraceID().String()),
			slog.String(spanIDKey, spanContext.SpanID().String()),
		})
	}

	for _, derive := range h.derivers {
		handler = derive(handler)
	}

	return handler.Handle(ctx, record)
}

func (h traceCorrelatingHandler) WithAttrs(attrs []slog.Attr) slog.Handler {
	return h.deriving(func(next slog.Handler) slog.Handler { return next.WithAttrs(attrs) })
}

func (h traceCorrelatingHandler) WithGroup(name string) slog.Handler {
	return h.deriving(func(next slog.Handler) slog.Handler { return next.WithGroup(name) })
}

func (h traceCorrelatingHandler) deriving(derive func(slog.Handler) slog.Handler) traceCorrelatingHandler {
	return traceCorrelatingHandler{root: h.root, derivers: append(slices.Clip(h.derivers), derive)}
}
