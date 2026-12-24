// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"bytes"
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"regexp"
	"strings"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	knownTraceID      = "4bf92f3577b34da6a3ce929d0e0e4736"
	knownParentSpanID = "00f067aa0ba902b7"
	knownTraceparent  = "00-" + knownTraceID + "-" + knownParentSpanID + "-01"
)

var spanIDPattern = regexp.MustCompile(`^[0-9a-f]{16}$`)

func TestRequestLogCarriesTheTraceOfTheIncomingTraceparent(t *testing.T) {
	t.Parallel()

	_, stdout := serve(t, httptest.NewRequestWithContext(t.Context(), http.MethodGet, "/matches", nil))

	line := logLineWithTraceID(t, stdout, knownTraceID)

	if line["service"] != "live" {
		t.Errorf("service = %v, want %q", line["service"], "live")
	}

	spanID, _ := line["span_id"].(string)
	if !spanIDPattern.MatchString(spanID) || spanID == knownParentSpanID {
		t.Errorf("span_id = %q, want a new 16-hex span id other than the parent %q", spanID, knownParentSpanID)
	}

	for _, key := range []string{"level", "message"} {
		if value, _ := line[key].(string); value == "" {
			t.Errorf("%s is missing in %v", key, line)
		}
	}

	timestamp, _ := line["timestamp"].(string)
	parsed, err := time.Parse(time.RFC3339Nano, timestamp)
	if err != nil || !strings.HasSuffix(timestamp, "Z") || parsed.IsZero() {
		t.Errorf("timestamp = %q, want RFC 3339 in UTC", timestamp)
	}
}

func TestRequestLogLeavesOutBodyAndAuthorization(t *testing.T) {
	t.Parallel()

	request := httptest.NewRequestWithContext(t.Context(), http.MethodPost, "/matches", strings.NewReader("body-secret-7f3a"))
	request.Header.Set("Authorization", "Bearer token-secret-9c1e")

	_, stdout := serve(t, request)

	logLineWithTraceID(t, stdout, knownTraceID)

	for _, secret := range []string{"body-secret-7f3a", "token-secret-9c1e"} {
		if strings.Contains(stdout, secret) {
			t.Errorf("stdout contains %q:\n%s", secret, stdout)
		}
	}
}

var settings = app.Settings{
	Access:           app.Access{WebOrigin: "http://localhost:3000", Hosts: []string{"example.com"}},
	AbandonedAfter:   app.DefaultAbandonedAfter,
	MaxActiveReplays: app.DefaultMaxActiveReplays,
	GapAfter:         app.DefaultGapAfter,
	CheckAfter:       app.DefaultCheckAfter,
}

func fakePorts(readiness domain.ReadinessCheck) app.Ports {
	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	publisher, retries := testsupport.NewFakeMatchEventPublisher(clock), testsupport.NewFakeRetryQueue()

	return app.Ports{
		Readiness:    readiness,
		Matches:      testsupport.NewFakeMatchSource(),
		Results:      testsupport.NewFakeMatchResultSource(),
		Replays:      testsupport.NewFakeReplayStore(clock),
		Events:       testsupport.NewFakeMatchEventStore(clock),
		Publisher:    publisher,
		Subscription: testsupport.NewFakeMatchEventSubscription(publisher, retries),
		Retries:      retries,
		DeadLetters:  testsupport.NewFakeDeadLetterQueue(),
		Clock:        clock,
		IDs:          &testsupport.FakeReplayIDGenerator{},
	}
}

func serve(t *testing.T, request *http.Request) (*httptest.ResponseRecorder, string) {
	t.Helper()

	var stdout bytes.Buffer

	svc, err := app.New(t.Context(), &stdout, fakePorts(testsupport.NewFakeReadinessCheck()), settings)
	if err != nil {
		t.Fatalf("app.New: %v", err)
	}

	t.Cleanup(func() {
		if err := svc.Shutdown(context.WithoutCancel(t.Context())); err != nil {
			t.Errorf("shutdown: %v", err)
		}
	})

	request.Header.Set("traceparent", knownTraceparent)

	response := httptest.NewRecorder()
	svc.Handler.ServeHTTP(response, request)

	return response, stdout.String()
}

func logLineWithTraceID(t *testing.T, stdout, traceID string) map[string]any {
	t.Helper()

	for raw := range strings.Lines(stdout) {
		var line map[string]any
		if err := json.Unmarshal([]byte(raw), &line); err != nil {
			t.Fatalf("stdout line is not JSON: %q: %v", raw, err)
		}

		if line["trace_id"] == traceID {
			return line
		}
	}

	t.Fatalf("no log line with trace_id %q in stdout:\n%s", traceID, stdout)

	return nil
}
