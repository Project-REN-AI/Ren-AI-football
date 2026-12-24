// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi_test

import (
	"encoding/json"
	"net/http"
	"slices"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	firstReplayID domain.ReplayID = "00000000-0000-4000-8000-000000000001"

	eventsPath     = firstReplay + "/events"
	scoreboardPath = firstReplay + "/scoreboard"
)

func worldWithStoredEvents(t *testing.T, events ...domain.MatchEvent) *world {
	t.Helper()

	world := worldWithLinkedMatch(t)
	post(t, world, linkedBody)

	for _, event := range events {
		event.Replay = firstReplayID
		if _, err := world.events.Store(t.Context(), event, world.clock.Now().Add(24*time.Hour)); err != nil {
			t.Fatal(err)
		}
	}

	return world
}

func periodStarts(indexes ...int) []domain.MatchEvent {
	var events []domain.MatchEvent
	for _, index := range indexes {
		events = append(events, domain.MatchEvent{Index: index, TotalEvents: 300, Period: 1, Type: domain.EventPeriodStart, Team: domain.SideAway})
	}

	return events
}

func upTo(last int) []int {
	var indexes []int
	for index := 1; index <= last; index++ {
		indexes = append(indexes, index)
	}

	return indexes
}

func TestReadsTheStoredEventsAsTheContractSays(t *testing.T) {
	t.Parallel()

	world := worldWithStoredEvents(t, periodStarts(2)...)

	assertJSON(t, get(t, world, eventsPath), http.StatusOK, "MatchEventPage", map[string]any{
		"items": []any{map[string]any{
			"replay": string(firstReplayID), "index": 2, "totalEvents": 300, "period": 1, "periodTimeMs": 0,
			"minute": 0, "second": 0, "type": "PERIOD_START", "team": "AWAY",
		}},
	})
	assertJSON(t, get(t, world, eventsPath+"?from=3"), http.StatusOK, "MatchEventPage", map[string]any{"items": []any{}})
}

func TestReadsTheEventsOfARangeAPageAtATime(t *testing.T) {
	t.Parallel()

	world := worldWithStoredEvents(t, periodStarts(upTo(260)...)...)

	for query, want := range map[string]struct {
		indexes []int
		next    int
	}{
		"":                         {upTo(50), 51},
		"?limit=200":               {upTo(200), 201},
		"?from=201&limit=200":      {upTo(260)[200:], 0},
		"?from=3&to=5":             {[]int{3, 4, 5}, 0},
		"?from=3&to=5&limit=2":     {[]int{3, 4}, 5},
		"?from=5&to=5&limit=1":     {[]int{5}, 0},
		"?from=259&to=2147483647":  {[]int{259, 260}, 0},
		"?from=2147483647&limit=1": {nil, 0},
	} {
		var page struct {
			Items []struct {
				Index int `json:"index"`
			} `json:"items"`
			Next int `json:"next"`
		}

		got := get(t, world, eventsPath+query)
		if err := json.Unmarshal(got.body, &page); err != nil || got.status != http.StatusOK {
			t.Fatalf("GET %s = %d %s", query, got.status, got.body)
		}

		var indexes []int
		for _, item := range page.Items {
			indexes = append(indexes, item.Index)
		}

		if !slices.Equal(indexes, want.indexes) || page.Next != want.next {
			t.Errorf("GET %s has the events %v and next %d, want %v and %d", query, indexes, page.Next, want.indexes, want.next)
		}
	}
}

func TestReadsTheScoreboardAtAnEvent(t *testing.T) {
	t.Parallel()

	goal := func(index, period int, team domain.Side) domain.MatchEvent {
		return domain.MatchEvent{Index: index, Period: period, Type: domain.EventShot, Team: team, Shot: &domain.Shot{Outcome: domain.ShotGoal}}
	}
	world := worldWithStoredEvents(t, goal(2, 1, domain.SideHome), goal(4, 5, domain.SideAway))

	assertJSON(t, get(t, world, scoreboardPath+"?index=1"), http.StatusOK, "Scoreboard", map[string]any{"index": 1, "home": 0, "away": 0})
	assertJSON(t, get(t, world, scoreboardPath+"?index=3"), http.StatusOK, "Scoreboard", map[string]any{"index": 3, "home": 1, "away": 0})
	assertJSON(t, get(t, world, scoreboardPath+"?index=2147483647"), http.StatusOK, "Scoreboard", map[string]any{
		"index": 2147483647, "home": 1, "away": 0, "penaltyShootout": map[string]any{"home": 0, "away": 1},
	})
}

func TestAnEventOrAScoreboardThatIsNotAskedForRightIsAnInvalidRequest(t *testing.T) {
	t.Parallel()

	world := worldWithStoredEvents(t)

	for target, want := range map[string][]string{
		eventsPath + "?from=0&to=x&limit=201": {"parameter from", "parameter to", "parameter limit"},
		eventsPath + "?limit=0":               {"parameter limit"},
		eventsPath + "?limit=":                {"parameter limit"},
		eventsPath + "?limit=1&limit=2":       {"parameter limit"},
		eventsPath + "?from=%2B1":             {"parameter from"},
		eventsPath + "?from=1.0":              {"parameter from"},
		eventsPath + "?from=2147483648":       {"parameter from"},
		eventsPath + "?from=5&to=4":           {"parameter to"},
		eventsPath + "?from=5%&to=6;":         {"parameter from", "parameter to"},
		scoreboardPath + "?index=5;":          {"parameter index"},
		scoreboardPath + "?index=%zz":         {"parameter index"},
		scoreboardPath:                        {"parameter index"},
		scoreboardPath + "?index=0":           {"parameter index"},
		scoreboardPath + "?index=-1":          {"parameter index"},
		scoreboardPath + "?index=2147483648":  {"parameter index"},
		"/replays/1/events":                   {"parameter id"},
		"/replays/1/scoreboard?index=1":       {"parameter id"},
	} {
		request := newRequest(t, http.MethodGet, target, nil)
		assertInvalidRequest(t, get(t, world, target), request.URL.Path, want...)
	}
}

func TestTheEventsAndTheScoreboardOfAReplayGoWithIt(t *testing.T) {
	t.Parallel()

	for _, path := range []string{eventsPath, scoreboardPath} {
		target := path + "?index=9"
		world := worldWithStoredEvents(t, periodStarts(1)...)

		world.events.Stop()
		assertProblemAt(t, get(t, world, target), http.StatusServiceUnavailable, "common.dependency-unavailable", path)
		world.events.Start()

		world.store.Stop()
		assertProblemAt(t, get(t, world, target), http.StatusServiceUnavailable, "common.dependency-unavailable", path)
		world.store.Start()

		if got := get(t, world, target); got.status != http.StatusOK {
			t.Errorf("GET %s = %d before the Replay expires, want %d", target, got.status, http.StatusOK)
		}

		world.clock.Advance(24 * time.Hour)
		assertProblemAt(t, get(t, world, target), http.StatusNotFound, "live.replay-not-found", path)
	}
}
