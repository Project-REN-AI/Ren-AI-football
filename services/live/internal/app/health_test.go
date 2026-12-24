// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

var healthPaths = []string{"/livez", "/readyz"}

func TestHealthChecksAnswerOKWithoutAccessLog(t *testing.T) {
	t.Parallel()

	for _, path := range healthPaths {
		t.Run(path, func(t *testing.T) {
			t.Parallel()

			response, stdout := serve(t, httptest.NewRequestWithContext(t.Context(), http.MethodGet, path, nil))

			if response.Code != http.StatusOK {
				t.Errorf("GET %s = %d, want %d", path, response.Code, http.StatusOK)
			}

			if stdout != "" {
				t.Errorf("GET %s wrote to stdout, want no access log:\n%s", path, stdout)
			}
		})
	}
}

func TestOnlyReadinessFailsWhileTheDependencyIsOut(t *testing.T) {
	t.Parallel()

	var stdout bytes.Buffer

	readiness := testsupport.NewFakeReadinessCheck()

	svc, err := app.New(t.Context(), &stdout, fakePorts(readiness), settings)
	if err != nil {
		t.Fatalf("app.New: %v", err)
	}

	t.Cleanup(func() { _ = svc.Shutdown(context.WithoutCancel(t.Context())) })

	probe := func(path string) *httptest.ResponseRecorder {
		response := httptest.NewRecorder()
		svc.Handler.ServeHTTP(response, httptest.NewRequestWithContext(t.Context(), http.MethodGet, path, nil))

		return response
	}

	readiness.Stop()

	if got := probe("/livez").Code; got != http.StatusOK {
		t.Errorf("GET /livez = %d with the dependency out, want %d", got, http.StatusOK)
	}

	unready := probe("/readyz")
	if unready.Code != http.StatusServiceUnavailable {
		t.Errorf("GET /readyz = %d with the dependency out, want %d", unready.Code, http.StatusServiceUnavailable)
	}

	var problem struct {
		Code    string `json:"code"`
		TraceID string `json:"traceId"`
	}
	if err := json.Unmarshal(unready.Body.Bytes(), &problem); err != nil || problem.Code != "common.dependency-unavailable" {
		t.Fatalf("GET /readyz answered %s, want a common.dependency-unavailable Problem", unready.Body)
	}

	line := logLineWithTraceID(t, stdout.String(), problem.TraceID)
	if cause, _ := line["error"].(string); line["level"] != "WARN" || cause == "" {
		t.Errorf("log line = %v, want a WARN with the cause", line)
	}

	readiness.Start()

	if got := probe("/readyz").Code; got != http.StatusOK {
		t.Errorf("GET /readyz = %d with the dependency back, want %d", got, http.StatusOK)
	}
}

func TestHealthChecksExportNoSpan(t *testing.T) {
	collector := &otlpCollector{}
	receiver := httptest.NewServer(collector)
	t.Cleanup(receiver.Close)

	t.Setenv("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT", receiver.URL+"/v1/traces")

	svc, err := app.New(t.Context(), io.Discard, fakePorts(testsupport.NewFakeReadinessCheck()), settings)
	if err != nil {
		t.Fatalf("app.New: %v", err)
	}

	for _, target := range append([]string{"/matches"}, healthPaths...) {
		request := httptest.NewRequestWithContext(t.Context(), http.MethodGet, target, nil)
		request.Header.Set("traceparent", knownTraceparent)
		svc.Handler.ServeHTTP(httptest.NewRecorder(), request)
	}

	if err := svc.Shutdown(context.WithoutCancel(t.Context())); err != nil {
		t.Fatalf("shutdown: %v", err)
	}

	exported := collector.received()
	if !strings.Contains(exported, http.MethodGet) {
		t.Fatalf("no span for GET /matches reached the OTLP endpoint, so the export cannot prove an absence")
	}

	for _, path := range healthPaths {
		if strings.Contains(exported, path) {
			t.Errorf("a span for %s reached the OTLP endpoint, want none", path)
		}
	}
}
