// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka

import (
	"context"

	"github.com/twmb/franz-go/pkg/kgo"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/codes"
	semconv "go.opentelemetry.io/otel/semconv/v1.43.0"
	"go.opentelemetry.io/otel/trace"
)

const tracerName = "github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"

type headerCarrier struct {
	record *kgo.Record
}

func (c headerCarrier) Get(key string) string {
	for _, header := range c.record.Headers {
		if header.Key == key {
			return string(header.Value)
		}
	}

	return ""
}

func (c headerCarrier) Set(key, value string) {
	c.record.Headers = append(c.record.Headers, kgo.RecordHeader{Key: key, Value: []byte(value)})
}

func (c headerCarrier) Keys() []string {
	keys := make([]string, 0, len(c.record.Headers))
	for _, header := range c.record.Headers {
		keys = append(keys, header.Key)
	}

	return keys
}

func startPublishing(ctx context.Context, record *kgo.Record) (context.Context, trace.Span) {
	ctx, span := startSpan(ctx, "publish", record.Topic, trace.SpanKindProducer)
	otel.GetTextMapPropagator().Inject(ctx, headerCarrier{record: record})

	return ctx, span
}

func startProcessing(ctx context.Context, record *kgo.Record) (context.Context, trace.Span) {
	return startSpan(otel.GetTextMapPropagator().Extract(ctx, headerCarrier{record: record}), "process", record.Topic, trace.SpanKindConsumer)
}

func startSpan(ctx context.Context, operation, topic string, kind trace.SpanKind) (context.Context, trace.Span) {
	return otel.Tracer(tracerName).Start(ctx, operation+" "+topic, trace.WithSpanKind(kind),
		trace.WithAttributes(semconv.MessagingSystemKafka, semconv.MessagingDestinationName(topic)))
}

func endSpan(span trace.Span, err error) {
	if err != nil {
		span.SetStatus(codes.Error, err.Error())
	}

	span.End()
}
