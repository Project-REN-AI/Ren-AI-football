// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package problem_test

import (
	"bytes"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"testing"

	"github.com/santhosh-tekuri/jsonschema/v6"
	"go.opentelemetry.io/otel/trace"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/httpapi/problem"
)

const (
	knownTraceID     = "4bf92f3577b34da6a3ce929d0e0e4736"
	sharedSchemaPath = "../../../../../../contracts/problem/schema.json"
)

func TestInvalidRequestListsEveryFieldByItsLocator(t *testing.T) {
	t.Parallel()

	got := writeInvalidRequest(t,
		problem.BodyFieldError("/match/kickoff", "kickoff is not a date-time"),
		problem.MissingParameter("name"))

	if got.Code != http.StatusBadRequest {
		t.Errorf("status = %d, want %d", got.Code, http.StatusBadRequest)
	}

	if contentType := got.Header().Get("Content-Type"); contentType != "application/problem+json" {
		t.Errorf("Content-Type = %q, want %q", contentType, "application/problem+json")
	}

	validateAgainstSharedSchema(t, got.Body.Bytes())

	var body struct {
		Code   string              `json:"code"`
		Detail string              `json:"detail"`
		Errors []map[string]string `json:"errors"`
	}
	if err := json.Unmarshal(got.Body.Bytes(), &body); err != nil {
		t.Fatalf("body is not JSON: %s: %v", got.Body, err)
	}

	want := []map[string]string{
		{"pointer": "/match/kickoff", "detail": "kickoff is not a date-time"},
		{"parameter": "name", "detail": "name is required"},
	}
	if body.Code != "common.invalid-request" || body.Detail != "The request has 2 invalid fields." {
		t.Errorf("code, detail = %q, %q, want %q, %q", body.Code, body.Detail,
			"common.invalid-request", "The request has 2 invalid fields.")
	}

	if len(body.Errors) != len(want) {
		t.Fatalf("errors = %v, want %v", body.Errors, want)
	}

	for i := range want {
		if len(body.Errors[i]) != len(want[i]) {
			t.Errorf("errors[%d] = %v, want %v", i, body.Errors[i], want[i])
		}

		for key, value := range want[i] {
			if body.Errors[i][key] != value {
				t.Errorf("errors[%d].%s = %q, want %q", i, key, body.Errors[i][key], value)
			}
		}
	}
}

func TestBodyFieldErrorKeepsThePointerToTheWholeDocument(t *testing.T) {
	t.Parallel()

	got := writeInvalidRequest(t, problem.BodyFieldError("", "body is not an object"))

	validateAgainstSharedSchema(t, got.Body.Bytes())

	if !bytes.Contains(got.Body.Bytes(), []byte(`"pointer":""`)) {
		t.Errorf("body lacks the empty pointer: %s", got.Body)
	}

	if !bytes.Contains(got.Body.Bytes(), []byte(`"detail":"The request has 1 invalid field."`)) {
		t.Errorf("body lacks the singular detail: %s", got.Body)
	}
}

func writeInvalidRequest(t *testing.T, first problem.FieldError, rest ...problem.FieldError) *httptest.ResponseRecorder {
	t.Helper()

	traceID, err := trace.TraceIDFromHex(knownTraceID)
	if err != nil {
		t.Fatalf("trace id: %v", err)
	}

	spanID, err := trace.SpanIDFromHex("00f067aa0ba902b7")
	if err != nil {
		t.Fatalf("span id: %v", err)
	}

	ctx := trace.ContextWithSpanContext(t.Context(),
		trace.NewSpanContext(trace.SpanContextConfig{TraceID: traceID, SpanID: spanID}))

	request := httptest.NewRequestWithContext(ctx, http.MethodPost, "/matches?dry-run=true", nil)
	recorder := httptest.NewRecorder()

	problem.NewWriter(slog.New(slog.NewJSONHandler(io.Discard, nil))).WriteInvalidRequest(recorder, request, first, rest...)

	return recorder
}

func validateAgainstSharedSchema(t *testing.T, body []byte) {
	t.Helper()

	path, err := filepath.Abs(sharedSchemaPath)
	if err != nil {
		t.Fatalf("resolve schema path: %v", err)
	}

	schema, err := jsonschema.NewCompiler().Compile(path)
	if err != nil {
		t.Fatalf("compile %s: %v", path, err)
	}

	instance, err := jsonschema.UnmarshalJSON(bytes.NewReader(body))
	if err != nil {
		t.Fatalf("body is not JSON: %q: %v", body, err)
	}

	if err := schema.Validate(instance); err != nil {
		t.Errorf("body does not match the shared Problem schema: %s\n%v", body, err)
	}
}
