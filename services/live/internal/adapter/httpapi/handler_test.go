// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi_test

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"testing/synctest"
	"time"

	"github.com/santhosh-tekuri/jsonschema/v6"
	"go.yaml.in/yaml/v3"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	knownTraceID     = "4bf92f3577b34da6a3ce929d0e0e4736"
	knownTraceparent = "00-" + knownTraceID + "-00f067aa0ba902b7-01"
	sharedSchemaPath = "../../../../../contracts/problem/schema.json"
	registryPath     = "../../../../../contracts/problem/codes.yaml"
	problemTypeBase  = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"

	composeProbeTimeout = 3 * time.Second
)

type exchange struct {
	status      int
	contentType string
	allow       string
	header      http.Header
	body        []byte
	problem     map[string]any
	logLines    []map[string]any
}

func TestReadinessIsAnUnavailableProblemWhileTheDependencyIsOut(t *testing.T) {
	t.Parallel()

	readiness := testsupport.NewFakeReadinessCheck()
	readiness.Stop()

	got := serveReadiness(t, readiness, http.MethodGet, "/readyz")

	assertProblemAt(t, got, http.StatusServiceUnavailable, "common.dependency-unavailable", "/readyz")
	assertHidden(t, got, "the dependency is out")
	assertLogLine(t, got, "WARN", "the dependency is out")
}

func TestReadinessAnswersWithinTheProbeTimeoutWhenTheDependencyHangs(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		started := time.Now()
		response := httptest.NewRecorder()

		httpapi.NewHandler(hangingCheck{}, newWorld().replays(), unwatched, access, slog.New(slog.DiscardHandler)).
			ServeHTTP(response, httptest.NewRequestWithContext(t.Context(), http.MethodGet, "/readyz", nil))

		if elapsed := time.Since(started); response.Code != http.StatusServiceUnavailable || elapsed >= composeProbeTimeout {
			t.Errorf("GET /readyz = %d after %v, want %d in less than %v", response.Code, elapsed, http.StatusServiceUnavailable, composeProbeTimeout)
		}
	})
}

func TestUnknownRouteIsANotFoundProblem(t *testing.T) {
	t.Parallel()

	got := serve(t, http.MethodGet, "/matches?season=2026")

	assertProblemAt(t, got, http.StatusNotFound, "common.not-found", "/matches")
}

func TestServeMuxRedirectsPassThrough(t *testing.T) {
	t.Parallel()

	got := serve(t, http.MethodGet, "/x/../livez")

	if got.status != http.StatusTemporaryRedirect || got.contentType == "application/problem+json" {
		t.Errorf("GET /x/../livez = %d %q, want a plain %d", got.status, got.contentType, http.StatusTemporaryRedirect)
	}
}

func TestWrongMethodIsAMethodNotAllowedProblemWithAllow(t *testing.T) {
	t.Parallel()

	got := serve(t, http.MethodPost, "/readyz")

	assertProblemAt(t, got, http.StatusMethodNotAllowed, "common.method-not-allowed", "/readyz")

	if got.allow != "GET, HEAD" {
		t.Errorf("Allow = %q, want %q", got.allow, "GET, HEAD")
	}
}

func unwatched(w http.ResponseWriter, _ *http.Request, id domain.ReplayID, after int) {
	w.WriteHeader(http.StatusSwitchingProtocols)
	_, _ = fmt.Fprintf(w, "%s after %d", id, after)
}

type hangingCheck struct{}

func (hangingCheck) Check(ctx context.Context) error {
	<-ctx.Done()

	return ctx.Err()
}

func serve(t *testing.T, method, target string) exchange {
	t.Helper()

	return serveReadiness(t, testsupport.NewFakeReadinessCheck(), method, target)
}

func serveReadiness(t *testing.T, readiness domain.ReadinessCheck, method, target string) exchange {
	t.Helper()

	return send(t, readiness, newWorld(), httptest.NewRequestWithContext(t.Context(), method, target, nil))
}

func send(t *testing.T, readiness domain.ReadinessCheck, world *world, request *http.Request) exchange {
	t.Helper()

	if request.Host == "example.com" {
		request.Host = knownHost
	}

	return exchangeWith(t, request, func(logger *slog.Logger) http.Handler {
		return httpapi.NewHandler(readiness, world.replays(), unwatched, access, logger)
	})
}

func exchangeWith(t *testing.T, request *http.Request, handler func(logger *slog.Logger) http.Handler) exchange {
	t.Helper()

	var stdout bytes.Buffer

	signals, err := telemetry.Setup(t.Context(), "live", &stdout)
	if err != nil {
		t.Fatalf("telemetry.Setup: %v", err)
	}

	t.Cleanup(func() {
		if err := signals.Shutdown(context.WithoutCancel(t.Context())); err != nil {
			t.Errorf("shutdown: %v", err)
		}
	})

	request.Header.Set("traceparent", knownTraceparent)

	recorder := httptest.NewRecorder()
	signals.Instrument(handler(signals.Logger())).ServeHTTP(recorder, request)

	got := exchange{
		status:      recorder.Code,
		contentType: recorder.Header().Get("Content-Type"),
		allow:       recorder.Header().Get("Allow"),
		header:      recorder.Header(),
		body:        recorder.Body.Bytes(),
		logLines:    jsonLines(t, stdout.String()),
	}
	_ = json.Unmarshal(got.body, &got.problem)

	return got
}

func assertProblemAt(t *testing.T, got exchange, status int, code, instance string) {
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
		"instance": instance,
	}
	for key, value := range want {
		if got.problem[key] != value {
			t.Errorf("%s = %v, want %v in %s", key, got.problem[key], value, got.body)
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
