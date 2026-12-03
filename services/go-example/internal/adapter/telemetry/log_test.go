// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package telemetry_test

import (
	"bytes"
	"encoding/json"
	"strings"
	"testing"

	"go.opentelemetry.io/otel/trace"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/telemetry"
)

func TestGroupedRecordKeepsTraceCorrelationAtTheTop(t *testing.T) {
	t.Parallel()

	spanContext := trace.NewSpanContext(trace.SpanContextConfig{
		TraceID:    trace.TraceID{0x4b, 0xf9, 0x2f, 0x35, 0x77, 0xb3, 0x4d, 0xa6, 0xa3, 0xce, 0x92, 0x9d, 0x0e, 0x0e, 0x47, 0x36},
		SpanID:     trace.SpanID{0x00, 0xf0, 0x67, 0xaa, 0x0b, 0xa9, 0x02, 0xb7},
		TraceFlags: trace.FlagsSampled,
	})
	ctx := trace.ContextWithSpanContext(t.Context(), spanContext)

	var stdout bytes.Buffer

	telemetry.NewStdoutLogger(&stdout, "go-example").WithGroup("request").InfoContext(ctx, "grouped", "id", 7)

	var line map[string]any
	if err := json.Unmarshal(stdout.Bytes(), &line); err != nil {
		t.Fatalf("stdout is not one JSON line: %q: %v", stdout.String(), err)
	}

	if line["trace_id"] != "4bf92f3577b34da6a3ce929d0e0e4736" || line["span_id"] != "00f067aa0ba902b7" {
		t.Errorf("trace_id, span_id = %v, %v, want them at the top level: %s", line["trace_id"], line["span_id"], stdout.String())
	}

	group, _ := line["request"].(map[string]any)
	if group["id"] != float64(7) {
		t.Errorf("request.id = %v, want 7 inside the group: %s", group["id"], stdout.String())
	}
}

func TestCallerAttributesNamedLikeTheLogModelKeepTheLineIntact(t *testing.T) {
	t.Parallel()

	var stdout bytes.Buffer

	logger := telemetry.NewStdoutLogger(&stdout, "go-example").With("level", "pro")
	logger.Info("kickoff", "time", "45:00", "msg", "caller", "timestamp", 1, "message", "x", "service", "y", "trace_id", "z", "span_id", "w")

	output := stdout.String()
	for _, key := range []string{"timestamp", "level", "message", "service", "trace_id", "span_id"} {
		if count := strings.Count(output, `"`+key+`":`); count > 1 {
			t.Errorf("key %q appears %d times in %s", key, count, output)
		}
	}

	var line map[string]any
	if err := json.Unmarshal(stdout.Bytes(), &line); err != nil {
		t.Fatalf("stdout is not one JSON line: %q: %v", output, err)
	}

	if line["message"] != "kickoff" || line["level"] != "INFO" || line["service"] != "go-example" {
		t.Errorf("message, level, service = %v, %v, %v, want kickoff, INFO, go-example: %s", line["message"], line["level"], line["service"], output)
	}

	if line["attr.time"] != "45:00" || line["attr.msg"] != "caller" || line["attr.level"] != "pro" {
		t.Errorf("caller attributes not kept under attr.: %s", output)
	}
}
