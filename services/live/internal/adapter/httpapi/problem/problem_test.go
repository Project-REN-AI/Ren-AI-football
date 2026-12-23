// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package problem_test

import (
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"github.com/santhosh-tekuri/jsonschema/v6"
	"go.opentelemetry.io/otel/trace"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const sharedSchemaPath = "../../../../../../contracts/problem/schema.json"

func TestErrorsWithoutAMappedCodeAreInternalProblemsThatOnlyLogTheCause(t *testing.T) {
	t.Parallel()

	cases := []struct {
		name       string
		err        error
		loggedCode any
	}{
		{name: "unexpected error", err: errors.New("secret-9c1e failed")},
		{name: "unmapped DomainError", err: domain.NewDomainError("live.unmapped-rule", "secret-9c1e failed"), loggedCode: "live.unmapped-rule"},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			t.Parallel()

			got, logged := writeError(t, tc.err)

			assertProblem(t, got, http.StatusInternalServerError, "common.internal-error")

			if body := got.Body.String(); strings.Contains(body, "secret-9c1e") || strings.Contains(body, "unmapped-rule") {
				t.Errorf("body leaks the cause: %s", body)
			}

			if logged["level"] != "ERROR" || logged["error"] != "secret-9c1e failed" || logged["code"] != tc.loggedCode {
				t.Errorf("log line = %v, want an ERROR with the cause and code %v", logged, tc.loggedCode)
			}
		})
	}
}

func TestAWrappedDomainErrorKeepsItsCodeAndDetail(t *testing.T) {
	t.Parallel()

	cause := domain.NewDomainError(domain.DependencyUnavailableCode, "A dependency is out.")

	got, _ := writeError(t, fmt.Errorf("read the match: %w", cause))

	assertProblem(t, got, http.StatusServiceUnavailable, "common.dependency-unavailable")

	if !strings.Contains(got.Body.String(), `"detail":"A dependency is out."`) {
		t.Errorf("body lacks the detail of the DomainError: %s", got.Body)
	}
}

func writeError(t *testing.T, err error) (*httptest.ResponseRecorder, map[string]any) {
	t.Helper()

	ctx := trace.ContextWithSpanContext(t.Context(),
		trace.NewSpanContext(trace.SpanContextConfig{TraceID: trace.TraceID{1}, SpanID: trace.SpanID{1}}))

	var logs bytes.Buffer

	recorder := httptest.NewRecorder()
	problem.NewWriter(slog.New(slog.NewJSONHandler(&logs, nil))).
		WriteError(recorder, httptest.NewRequestWithContext(ctx, http.MethodGet, "/matches", nil), err)

	var logged map[string]any
	if logs.Len() > 0 {
		if err := json.Unmarshal(logs.Bytes(), &logged); err != nil {
			t.Fatalf("log is not one JSON line: %q: %v", logs.String(), err)
		}
	}

	return recorder, logged
}

func assertProblem(t *testing.T, got *httptest.ResponseRecorder, status int, code string) {
	t.Helper()

	if got.Code != status {
		t.Errorf("status = %d, want %d", got.Code, status)
	}

	path, err := filepath.Abs(sharedSchemaPath)
	if err != nil {
		t.Fatalf("resolve schema path: %v", err)
	}

	schema, err := jsonschema.NewCompiler().Compile(path)
	if err != nil {
		t.Fatalf("compile %s: %v", path, err)
	}

	instance, err := jsonschema.UnmarshalJSON(bytes.NewReader(got.Body.Bytes()))
	if err != nil {
		t.Fatalf("body is not JSON: %q: %v", got.Body, err)
	}

	if err := schema.Validate(instance); err != nil {
		t.Errorf("body does not match the shared Problem schema: %s\n%v", got.Body, err)
	}

	if body, _ := instance.(map[string]any); body["code"] != code {
		t.Errorf("code = %v, want %q", body["code"], code)
	}
}
