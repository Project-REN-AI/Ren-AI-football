// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"bytes"
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/app"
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

func TestHealthChecksExportNoSpan(t *testing.T) {
	collector := &otlpCollector{}
	receiver := httptest.NewServer(collector)
	t.Cleanup(receiver.Close)

	t.Setenv("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT", receiver.URL+"/v1/traces")

	svc, err := app.New(t.Context(), io.Discard)
	if err != nil {
		t.Fatalf("app.New: %v", err)
	}

	for _, target := range append([]string{"/greetings?name=Ren%20Football"}, healthPaths...) {
		request := httptest.NewRequestWithContext(t.Context(), http.MethodGet, target, nil)
		request.Header.Set("traceparent", knownTraceparent)
		svc.Handler.ServeHTTP(httptest.NewRecorder(), request)
	}

	if err := svc.Shutdown(context.WithoutCancel(t.Context())); err != nil {
		t.Fatalf("shutdown: %v", err)
	}

	exported := collector.received()
	if !strings.Contains(exported, "GET /greetings") {
		t.Fatalf("no span for GET /greetings reached the OTLP endpoint, so the export cannot prove an absence")
	}

	for _, path := range healthPaths {
		if strings.Contains(exported, path) {
			t.Errorf("a span for %s reached the OTLP endpoint, want none", path)
		}
	}
}

type otlpCollector struct {
	mu     sync.Mutex
	bodies bytes.Buffer
}

func (c *otlpCollector) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	body, err := io.ReadAll(r.Body)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)

		return
	}

	c.mu.Lock()
	c.bodies.Write(body)
	c.mu.Unlock()

	w.Header().Set("Content-Type", "application/x-protobuf")
	w.WriteHeader(http.StatusOK)
}

func (c *otlpCollector) received() string {
	c.mu.Lock()
	defer c.mu.Unlock()

	return c.bodies.String()
}
