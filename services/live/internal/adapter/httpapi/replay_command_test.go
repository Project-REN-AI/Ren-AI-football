// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi_test

import (
	"io"
	"maps"
	"net/http"
	"os"
	"strings"
	"testing"
	"time"

	"go.yaml.in/yaml/v3"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const documentedReplay domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"

func TestEachCommandAnswersTheReplayAsItLeavesIt(t *testing.T) {
	t.Parallel()

	world := worldWithLinkedMatch(t)
	want := post(t, world, linkedBody).problem

	for _, step := range []struct {
		command, body string
		changed       map[string]any
	}{
		{"pause", "", map[string]any{"state": "PAUSED"}},
		{"speed", `{"speed": 30}`, map[string]any{"speed": 30.0}},
		{"speed", `{"speed": 3e1}`, nil},
		{"resume", "", nil},
		{"end", "", map[string]any{"state": "ENDED"}},
	} {
		maps.Copy(want, step.changed)
		assertJSON(t, obey(t, world, firstReplay, step.command, step.body), http.StatusOK, "Replay", want)
		assertJSON(t, get(t, world, firstReplay), http.StatusOK, "Replay", want)
	}
}

func TestACommandWithoutBodyIgnoresWhatComesInIt(t *testing.T) {
	t.Parallel()

	for _, name := range []string{"pause", "resume", "end"} {
		for _, contentType := range []string{"", "text/plain", "application/json"} {
			world := worldWithLinkedMatch(t)
			post(t, world, linkedBody)

			request := newRequest(t, http.MethodPost, firstReplay+"/"+name, strings.NewReader(`{"`))
			request.Header.Set("Content-Type", contentType)

			if got := send(t, testsupport.NewFakeReadinessCheck(), world, request); got.status != http.StatusOK {
				t.Errorf("%s with a body of the type %q = %d %s, want %d", name, contentType, got.status, got.body, http.StatusOK)
			}
		}
	}
}

func TestACommandThatCannotBeObeyedIsAProblem(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		prepare func(*testing.T, *world)
		status  int
		code    string
	}{
		"the Replay does not exist": {func(*testing.T, *world) {}, http.StatusNotFound, "live.replay-not-found"},
		"the Replay expired": {func(t *testing.T, w *world) {
			t.Helper()
			post(t, w, linkedBody)
			w.clock.Advance(24 * time.Hour)
		}, http.StatusNotFound, "live.replay-not-found"},
		"the Replay ended": {func(t *testing.T, w *world) {
			t.Helper()
			post(t, w, linkedBody)
			obey(t, w, firstReplay, "end", "")
		}, http.StatusConflict, "live.replay-not-active"},
		"the store is out": {func(t *testing.T, w *world) {
			t.Helper()
			post(t, w, linkedBody)
			w.store.Stop()
		}, http.StatusServiceUnavailable, "common.dependency-unavailable"},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			world := worldWithLinkedMatch(t)
			tt.prepare(t, world)

			for command, body := range map[string]string{"pause": "", "resume": "", "end": "", "speed": `{"speed": 2}`} {
				path := firstReplay + "/" + command
				got := send(t, testsupport.NewFakeReadinessCheck(), world, newRequest(t, http.MethodPost, path, strings.NewReader(body)))
				assertProblemAt(t, got, tt.status, tt.code, path)
			}
		})
	}
}

func TestACommandToWhatIsNoReplayIDIsAnInvalidRequest(t *testing.T) {
	t.Parallel()

	for name, want := range map[string][]string{
		"pause": {"parameter id"}, "resume": {"parameter id"}, "end": {"parameter id"}, "speed": {"parameter id", "pointer /speed"},
	} {
		assertInvalidRequest(t, obey(t, newWorld(), "/replays/1", name, `{}`), "/replays/1/"+name, want...)
	}
}

func TestAParameterOfACommandThatDoesNotDecodeIsAnInvalidRequest(t *testing.T) {
	t.Parallel()

	for _, name := range []string{"pause", "resume", "end", "speed"} {
		world := worldWithLinkedMatch(t)
		post(t, world, linkedBody)
		assertInvalidRequest(t, obey(t, world, firstReplay, name+"?tab=%zz", `{"speed": 2}`), firstReplay+"/"+name, "parameter tab")
	}
}

func TestASpeedThatIsNotOneIsAnInvalidRequest(t *testing.T) {
	t.Parallel()

	const speedError = "pointer /speed"

	for name, tt := range map[string]struct {
		contentType, body string
		want              []string
	}{
		"empty":           {"application/json", "", nil},
		"not an object":   {"application/json", `30`, nil},
		"null":            {"application/json", `null`, nil},
		"too large":       {"application/json", `{"speed": 2}` + strings.Repeat(" ", 1<<20), nil},
		"no speed":        {"application/json", `{}`, []string{speedError}},
		"off the list":    {"application/json", `{"speed": 3}`, []string{speedError}},
		"half a speed":    {"application/json", `{"speed": 1.5}`, []string{speedError}},
		"in text":         {"application/json", `{"speed": "2"}`, []string{speedError}},
		"a null speed":    {"application/json", `{"speed": null}`, []string{speedError}},
		"another member":  {"application/json", `{"speed": 2, "match": "` + string(linkedMatch) + `"}`, []string{"pointer /match"}},
		"plain text":      {"text/plain", `{"speed": 2}`, []string{"parameter Content-Type"}},
		"no content type": {"", `{"speed": 2}`, []string{"parameter Content-Type"}},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			world := worldWithLinkedMatch(t)
			created := post(t, world, linkedBody)
			request := newRequest(t, http.MethodPost, firstReplay+"/speed", strings.NewReader(tt.body))
			request.Header.Set("Content-Type", tt.contentType)

			assertInvalidRequest(t, send(t, testsupport.NewFakeReadinessCheck(), world, request), firstReplay+"/speed", tt.want...)
			assertJSON(t, get(t, world, firstReplay), http.StatusOK, "Replay", created.problem)
		})
	}
}

func TestACreationAboveTheLimitIsRefusedUntilOneEnds(t *testing.T) {
	t.Parallel()

	world := worldWithLinkedMatch(t)
	for range maxActive {
		post(t, world, linkedBody)
	}

	assertProblemAt(t, post(t, world, linkedBody), http.StatusTooManyRequests, "live.too-many-replays", "/replays")
	obey(t, world, firstReplay, "end", "")

	if got := post(t, world, linkedBody); got.status != http.StatusCreated {
		t.Errorf("POST /replays once one ended = %d %s, want %d", got.status, got.body, http.StatusCreated)
	}
}

func TestTheDocumentedAnswersAreTheRealOnes(t *testing.T) {
	t.Parallel()

	paused := documented(t, "/replays/{id}/pause", "200", "application/json", "obeyed")

	for name, body := range map[string]string{"pause": "", "end": "", "speed": `{"speed": 10}`} {
		want := documented(t, "/replays/{id}/"+name, "200", "application/json", "obeyed")

		replay := replayOf(t, paused)
		replay.State = domain.ReplayPlaying

		assertJSON(t, obey(t, keeping(t, replay), documentedPath, name, body), http.StatusOK, "Replay", want)
	}

	ended := replayOf(t, paused)
	ended.State = domain.ReplayEnded
	refused := obey(t, keeping(t, ended), documentedPath, "pause", "")
	assertDocumented(t, refused, documentedIn(t, "components", "responses", "ReplayNotActive", "content", "application/problem+json", "examples", "ended", "value"))

	full := worldWithLinkedMatch(t)
	full.limit = domain.MaxActiveReplays

	for range full.limit {
		post(t, full, linkedBody)
	}

	assertDocumented(t, post(t, full, linkedBody), documented(t, "/replays", "429", "application/problem+json", "tooMany"))
}

const documentedPath = "/replays/" + string(documentedReplay)

func assertDocumented(t *testing.T, got exchange, want map[string]any) {
	t.Helper()

	if status, _ := want["status"].(int); got.status != status {
		t.Errorf("status = %d, want %d", got.status, status)
	}

	want["status"] = float64(got.status)
	if !maps.Equal(got.problem, want) {
		t.Errorf("answer = %v, want the documented %v", got.problem, want)
	}
}

func documented(t *testing.T, path, status, mediaType, example string) map[string]any {
	t.Helper()

	return documentedIn(t, "paths", path, "post", "responses", status, "content", mediaType, "examples", example, "value")
}

func documentedIn(t *testing.T, keys ...string) map[string]any {
	t.Helper()

	content, err := os.ReadFile(liveContractPath)
	if err != nil {
		t.Fatal(err)
	}

	var found map[string]any
	if err := yaml.Unmarshal(content, &found); err != nil {
		t.Fatal(err)
	}

	for _, key := range keys {
		inner, exists := found[key].(map[string]any)
		if !exists {
			t.Fatalf("the contract has no %s in %v", key, keys)
		}

		found = inner
	}

	return found
}

func replayOf(t *testing.T, body map[string]any) domain.Replay {
	t.Helper()

	instant := func(member string) time.Time {
		text, _ := body[member].(string)

		at, err := time.Parse(time.RFC3339, text)
		if err != nil {
			t.Fatal(err)
		}

		return at
	}

	return domain.Replay{
		ID: documentedReplay, Match: linkedMatch, Speed: domain.RealTime, TotalEvents: 4407,
		Reading: domain.MatchReading{Versions: domain.MatchVersions{
			Events: domain.RawRecordVersion{Version: 2}, FreezeFrames: &domain.RawRecordVersion{Version: 1},
		}},
		CreatedAt: instant("createdAt"), ExpiresAt: instant("expiresAt"), HasFreezeFrames: new(true),
	}
}

func keeping(t *testing.T, replay domain.Replay) *world {
	t.Helper()

	world := newWorld()
	if err := world.store.Create(t.Context(), replay); err != nil {
		t.Fatal(err)
	}

	return world
}

func obey(t *testing.T, world *world, replay, name, body string) exchange {
	t.Helper()

	var sent io.Reader
	if body != "" {
		sent = strings.NewReader(body)
	}

	return send(t, testsupport.NewFakeReadinessCheck(), world, newRequest(t, http.MethodPost, replay+"/"+name, sent))
}
