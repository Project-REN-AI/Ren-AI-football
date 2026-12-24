// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi_test

import (
	"encoding/base64"
	"net/http"
	"strings"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const streamPath = firstReplay + "/stream"

func handshake(t *testing.T, target string) *http.Request {
	t.Helper()

	request := newRequest(t, http.MethodGet, target, nil)
	for name, value := range map[string]string{
		"Origin": webOrigin, "Connection": "keep-alive, Upgrade", "Upgrade": "websocket",
		"Sec-WebSocket-Version": "13", "Sec-WebSocket-Key": sampleNonce(),
	} {
		request.Header.Set(name, value)
	}

	return request
}

func TestTheStreamOfAReplayOpensAfterTheIndexAsked(t *testing.T) {
	t.Parallel()

	for query, want := range map[string]string{"": "after 0", "?after=0": "after 0", "?after=17": "after 17", "?after=2147483647": "after 2147483647"} {
		got := send(t, testsupport.NewFakeReadinessCheck(), worldWithStoredEvents(t), handshake(t, streamPath+query))
		if got.status != http.StatusSwitchingProtocols || !strings.HasSuffix(string(got.body), want) {
			t.Errorf("GET %s = %d %s, want the stream %s", query, got.status, got.body, want)
		}

		assertLogLine(t, got, "INFO", `"http.response.status_code":101`)
	}
}

func TestAStreamThatIsNotAskedForRightIsAnInvalidRequest(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		change func(*http.Request)
		want   string
	}{
		"no origin":            {func(r *http.Request) { r.Header.Del("Origin") }, "parameter Origin"},
		"a foreign origin":     {func(r *http.Request) { r.Header.Set("Origin", "http://evil.example") }, "parameter Origin"},
		"an unknown host":      {func(r *http.Request) { r.Host = "evil.example" }, "parameter Host"},
		"no upgrade":           {func(r *http.Request) { r.Header.Del("Upgrade") }, "parameter Upgrade"},
		"another protocol":     {func(r *http.Request) { r.Header.Set("Upgrade", "h2c") }, "parameter Upgrade"},
		"HTTP 1.0":             {func(r *http.Request) { r.Proto, r.ProtoMinor = "HTTP/1.0", 0 }, "parameter Upgrade"},
		"another method":       {func(r *http.Request) { r.Method = http.MethodHead }, "parameter Upgrade"},
		"no connection":        {func(r *http.Request) { r.Header.Del("Connection") }, "parameter Connection"},
		"another version":      {func(r *http.Request) { r.Header.Set("Sec-WebSocket-Version", "8") }, "parameter Sec-WebSocket-Version"},
		"no key":               {func(r *http.Request) { r.Header.Del("Sec-WebSocket-Key") }, "parameter Sec-WebSocket-Key"},
		"a short key":          {func(r *http.Request) { r.Header.Set("Sec-WebSocket-Key", "c2hvcnQ=") }, "parameter Sec-WebSocket-Key"},
		"two keys":             {func(r *http.Request) { r.Header.Add("Sec-WebSocket-Key", sampleNonce()) }, "parameter Sec-WebSocket-Key"},
		"a negative index":     {func(r *http.Request) { r.URL.RawQuery = "after=-1" }, "parameter after"},
		"an index too large":   {func(r *http.Request) { r.URL.RawQuery = "after=2147483648" }, "parameter after"},
		"an index in text":     {func(r *http.Request) { r.URL.RawQuery = "after=last" }, "parameter after"},
		"an empty index":       {func(r *http.Request) { r.URL.RawQuery = "after=" }, "parameter after"},
		"an undecodable index": {func(r *http.Request) { r.URL.RawQuery = "after=1%" }, "parameter after"},
		"two indexes":          {func(r *http.Request) { r.URL.RawQuery = "after=1&after=2" }, "parameter after"},
		"an id that is no one": {func(r *http.Request) { r.URL.Path = "/replays/1/stream" }, "parameter id"},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			request := handshake(t, streamPath)
			tt.change(request)

			assertInvalidRequest(t, send(t, testsupport.NewFakeReadinessCheck(), worldWithStoredEvents(t), request), request.URL.Path, tt.want)
		})
	}
}

func TestAStreamThatCannotOpenIsAProblem(t *testing.T) {
	t.Parallel()

	missing := send(t, testsupport.NewFakeReadinessCheck(), newWorld(), handshake(t, streamPath))
	assertProblemAt(t, missing, http.StatusNotFound, "live.replay-not-found", streamPath)

	world := worldWithStoredEvents(t)
	world.store.Stop()

	out := send(t, testsupport.NewFakeReadinessCheck(), world, handshake(t, streamPath))
	assertProblemAt(t, out, http.StatusServiceUnavailable, "common.dependency-unavailable", streamPath)
}

func sampleNonce() string {
	return base64.StdEncoding.EncodeToString([]byte("the sample nonce"))
}
