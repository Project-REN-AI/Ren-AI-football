// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi_test

import (
	"net/http"
	"strings"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestOnlyTheOriginOfTheWebCalls(t *testing.T) {
	t.Parallel()

	for _, origin := range []string{"http://evil.example", "null", "http://localhost:3001", "https://localhost:3000", "http://localhost:3000.evil.example", ""} {
		for _, method := range []string{http.MethodGet, http.MethodPost, http.MethodOptions} {
			world := worldWithLinkedMatch(t)
			request := newRequest(t, method, "/replays", strings.NewReader(linkedBody))
			request.Header["Origin"] = []string{origin}
			request.Header.Set("Access-Control-Request-Method", http.MethodPost)

			got := send(t, testsupport.NewFakeReadinessCheck(), world, request)
			assertInvalidRequest(t, got, "/replays", "parameter Origin")

			if allowed := got.header.Get("Access-Control-Allow-Origin"); allowed != "" || world.store.Len() != 0 {
				t.Errorf("%s from %q allows %q and kept %d Replays, want none", method, origin, allowed, world.store.Len())
			}
		}
	}
}

func TestTwoOriginsAreRefused(t *testing.T) {
	t.Parallel()

	request := newRequest(t, http.MethodGet, firstReplay, nil)
	request.Header["Origin"] = []string{webOrigin, "http://evil.example"}

	assertInvalidRequest(t, send(t, testsupport.NewFakeReadinessCheck(), newWorld(), request), firstReplay, "parameter Origin")
}

func TestTheWebReadsTheAnswersErrorsIncluded(t *testing.T) {
	t.Parallel()

	for path, status := range map[string]int{replayability: http.StatusOK, firstReplay: http.StatusNotFound, "/nowhere": http.StatusNotFound} {
		request := newRequest(t, http.MethodGet, path, nil)
		request.Header.Set("Origin", webOrigin)

		got := send(t, testsupport.NewFakeReadinessCheck(), newWorld(), request)
		if got.status != status || got.header.Get("Access-Control-Allow-Origin") != webOrigin || got.header.Get("Vary") != "Origin" {
			t.Errorf("GET %s from the web = %d %v, want %d that it may read", path, got.status, got.header, status)
		}
	}
}

func TestTheWebMayAskBeforeItPosts(t *testing.T) {
	t.Parallel()

	world := worldWithLinkedMatch(t)
	request := newRequest(t, http.MethodOptions, "/replays", nil)
	request.Header.Set("Origin", webOrigin)
	request.Header.Set("Access-Control-Request-Method", http.MethodPost)
	request.Header.Set("Access-Control-Request-Headers", "content-type")

	got := send(t, testsupport.NewFakeReadinessCheck(), world, request)
	if got.status != http.StatusNoContent || got.header.Get("Access-Control-Allow-Origin") != webOrigin ||
		!strings.Contains(got.header.Get("Access-Control-Allow-Methods"), http.MethodPost) || got.header.Get("Access-Control-Allow-Headers") != "Content-Type" {
		t.Errorf("preflight = %d %v, want %d that allows a JSON POST", got.status, got.header, http.StatusNoContent)
	}

	if kept := world.store.Len(); kept != 0 {
		t.Errorf("the preflight kept %d Replays, want none", kept)
	}
}

func TestOnlyAKnownHostIsAnswered(t *testing.T) {
	t.Parallel()

	for host, known := range map[string]bool{
		knownHost: true, "LOCALHOST:8085": true, "127.0.0.1:8085": true,
		"evil.example": false, "evil.example:8085": false, "localhost": false, "localhost:8086": false, "": false,
	} {
		request := newRequest(t, http.MethodGet, replayability, nil)
		request.Host = host

		got := send(t, testsupport.NewFakeReadinessCheck(), worldWithLinkedMatch(t), request)
		if known {
			if got.status != http.StatusOK {
				t.Errorf("GET at the host %q = %d, want %d", host, got.status, http.StatusOK)
			}

			continue
		}

		assertInvalidRequest(t, got, replayability, "parameter Host")
	}
}

func TestTheProbesAnswerAnyHost(t *testing.T) {
	t.Parallel()

	for _, path := range []string{"/livez", "/readyz"} {
		request := newRequest(t, http.MethodGet, path, nil)
		request.Host = "127.0.0.1:8080"

		if got := send(t, testsupport.NewFakeReadinessCheck(), newWorld(), request); got.status != http.StatusOK {
			t.Errorf("GET %s = %d, want %d", path, got.status, http.StatusOK)
		}
	}
}
