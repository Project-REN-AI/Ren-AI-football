// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi_test

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/santhosh-tekuri/jsonschema/v6"
	"go.yaml.in/yaml/v3"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/httpapi"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/httpapi/problem"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
)

const (
	knownTraceID     = "4bf92f3577b34da6a3ce929d0e0e4736"
	knownTraceparent = "00-" + knownTraceID + "-00f067aa0ba902b7-01"
	sharedSchemaPath = "../../../../../contracts/problem/schema.json"
	registryPath     = "../../../../../contracts/problem/codes.yaml"
	problemTypeBase  = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"
)

type exchange struct {
	status      int
	contentType string
	body        []byte
	problem     map[string]any
	logLines    []map[string]any
}

func TestBlankNameIsAnUnprocessableProblem(t *testing.T) {
	t.Parallel()

	got := serve(t, domain.Greet, "/greetings?name=%20%20")

	assertProblem(t, got, http.StatusUnprocessableEntity, "example.blank-name")
	assertLogLine(t, got, "INFO", "")
}

func TestMissingNameIsAnInvalidRequestPointingAtTheParameter(t *testing.T) {
	t.Parallel()

	got := serve(t, domain.Greet, "/greetings")

	assertProblem(t, got, http.StatusBadRequest, "common.invalid-request")
	assertFieldErrors(t, got, map[string]any{"parameter": "name"})
	assertLogLine(t, got, "INFO", "")
}

func TestBodyFieldErrorIsAnInvalidRequestPointingAtTheMember(t *testing.T) {
	t.Parallel()

	got := serveHandler(t, func(logger *slog.Logger) http.Handler {
		problems := problem.NewWriter(logger)

		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			problems.WriteInvalidRequest(w, r,
				problem.BodyFieldError("/match/kickoff", "kickoff is not a date-time"),
				problem.ParameterError("name", "name is required"))
		})
	}, "/greetings?name=Scout")

	assertProblem(t, got, http.StatusBadRequest, "common.invalid-request")
	assertFieldErrors(t, got,
		map[string]any{"pointer": "/match/kickoff", "detail": "kickoff is not a date-time"},
		map[string]any{"parameter": "name", "detail": "name is required"})
}

func TestUnexpectedErrorIsAnInternalProblemThatHidesTheCause(t *testing.T) {
	t.Parallel()

	failing := func(string) (string, error) {
		return "", errors.New("pq: password authentication failed for user secret-7f3a")
	}

	got := serve(t, failing, "/greetings?name=Scout")

	assertProblem(t, got, http.StatusInternalServerError, "common.internal-error")
	assertHidden(t, got, "secret-7f3a")

	line := assertLogLine(t, got, "ERROR", "secret-7f3a")
	if _, hasCode := line["code"]; hasCode {
		t.Errorf("error log of a cause without ProblemCode has code %v", line["code"])
	}
}

func TestUnmappedDomainErrorIsAnInternalProblemLoggedWithItsCode(t *testing.T) {
	t.Parallel()

	unmapped := func(string) (string, error) {
		return "", domain.NewDomainError("example.unmapped-rule", "rule secret-9c1e broken")
	}

	got := serve(t, unmapped, "/greetings?name=Scout")

	assertProblem(t, got, http.StatusInternalServerError, "common.internal-error")
	assertHidden(t, got, "secret-9c1e", "example.unmapped-rule")

	line := assertLogLine(t, got, "ERROR", "secret-9c1e")
	if line["code"] != "example.unmapped-rule" {
		t.Errorf("error log code = %v, want %q: %v", line["code"], "example.unmapped-rule", line)
	}
}

func serve(t *testing.T, greet httpapi.Greeter, target string) exchange {
	t.Helper()

	return serveHandler(t, func(logger *slog.Logger) http.Handler {
		return httpapi.NewHandler(greet, logger)
	}, target)
}

func serveHandler(t *testing.T, newHandler func(*slog.Logger) http.Handler, target string) exchange {
	t.Helper()

	var stdout bytes.Buffer

	signals, err := telemetry.Setup(t.Context(), "go-example", &stdout)
	if err != nil {
		t.Fatalf("telemetry.Setup: %v", err)
	}

	t.Cleanup(func() {
		if err := signals.Shutdown(context.WithoutCancel(t.Context())); err != nil {
			t.Errorf("shutdown: %v", err)
		}
	})

	request := httptest.NewRequestWithContext(t.Context(), http.MethodGet, target, nil)
	request.Header.Set("traceparent", knownTraceparent)

	recorder := httptest.NewRecorder()
	signals.Instrument(newHandler(signals.Logger())).ServeHTTP(recorder, request)

	got := exchange{
		status:      recorder.Code,
		contentType: recorder.Header().Get("Content-Type"),
		body:        recorder.Body.Bytes(),
		logLines:    jsonLines(t, stdout.String()),
	}
	_ = json.Unmarshal(got.body, &got.problem)

	return got
}

func assertProblem(t *testing.T, got exchange, status int, code string) {
	t.Helper()

	registered := registryEntry(t, code)
	if registered.Status != status {
		t.Fatalf("%s is registered with status %d, want %d", code, registered.Status, status)
	}

	if got.status != status {
		t.Errorf("status = %d, want %d", got.status, status)
	}

	if got.contentType != "application/problem+json" {
		t.Errorf("Content-Type = %q, want %q", got.contentType, "application/problem+json")
	}

	validateAgainstSharedSchema(t, got.body)

	want := map[string]any{
		"type":     problemTypeBase + code + ".md",
		"title":    registered.Title,
		"status":   float64(status),
		"code":     code,
		"traceId":  knownTraceID,
		"instance": "/greetings",
	}
	for key, value := range want {
		if got.problem[key] != value {
			t.Errorf("%s = %v, want %v in %s", key, got.problem[key], value, got.body)
		}
	}
}

func assertFieldErrors(t *testing.T, got exchange, want ...map[string]any) {
	t.Helper()

	items, _ := got.problem["errors"].([]any)
	if len(items) != len(want) {
		t.Fatalf("errors = %v, want %d items in %s", got.problem["errors"], len(want), got.body)
	}

	for i, wantItem := range want {
		item, _ := items[i].(map[string]any)
		for key, value := range wantItem {
			if item[key] != value {
				t.Errorf("errors[%d].%s = %v, want %v in %s", i, key, item[key], value, got.body)
			}
		}

		if detail, _ := item["detail"].(string); detail == "" {
			t.Errorf("errors[%d] has no detail in %s", i, got.body)
		}
	}
}

func assertHidden(t *testing.T, got exchange, secrets ...string) {
	t.Helper()

	for _, secret := range append(secrets, "goroutine", ".go:", "*errors.") {
		if bytes.Contains(got.body, []byte(secret)) {
			t.Errorf("body leaks %q: %s", secret, got.body)
		}
	}
}

func assertLogLine(t *testing.T, got exchange, level, contains string) map[string]any {
	t.Helper()

	for _, line := range got.logLines {
		raw, _ := json.Marshal(line)
		if line["trace_id"] == knownTraceID && line["level"] == level && strings.Contains(string(raw), contains) {
			return line
		}
	}

	t.Fatalf("no %s log line with trace_id %q containing %q in %v", level, knownTraceID, contains, got.logLines)

	return nil
}

type registeredCode struct {
	Code   string `yaml:"code"`
	Status int    `yaml:"status"`
	Title  string `yaml:"title"`
}

func registryEntry(t *testing.T, code string) registeredCode {
	t.Helper()

	raw, err := os.ReadFile(registryPath)
	if err != nil {
		t.Fatalf("read registry: %v", err)
	}

	var registry struct {
		Codes []registeredCode `yaml:"codes"`
	}
	if err := yaml.Unmarshal(raw, &registry); err != nil {
		t.Fatalf("parse registry: %v", err)
	}

	for _, entry := range registry.Codes {
		if entry.Code == code {
			return entry
		}
	}

	t.Fatalf("%s is not in %s", code, registryPath)

	return registeredCode{}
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

func jsonLines(t *testing.T, stdout string) []map[string]any {
	t.Helper()

	var lines []map[string]any

	for raw := range strings.Lines(stdout) {
		var line map[string]any
		if err := json.Unmarshal([]byte(raw), &line); err != nil {
			t.Fatalf("stdout line is not JSON: %q: %v", raw, err)
		}

		lines = append(lines, line)
	}

	return lines
}
