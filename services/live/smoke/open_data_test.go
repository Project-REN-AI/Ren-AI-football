// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build smoke

package smoke_test

import (
	"context"
	"encoding/json/v2"
	"errors"
	"fmt"
	"io"
	"math"
	"net/http"
	"os"
	"regexp"
	"slices"
	"strconv"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/statsbomb"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	ingestionConfig  = "../../ingestion/src/ingestion/default_config.toml"
	matchEventSchema = "../../../contracts/live/match-event.schema.json"
	openDataURL      = "https://raw.githubusercontent.com/statsbomb/open-data/"

	euro2020Matches = "matches/55/43.json"

	replay domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"

	readDeadline = 2 * time.Minute
)

var configuredCommit = regexp.MustCompile(`(?m)^open_data_commit = "([0-9a-f]{40})"$`)

type openDataMatch struct {
	ID       int64 `json:"match_id"`
	HomeTeam struct {
		ID int64 `json:"home_team_id"`
	} `json:"home_team"`
	AwayTeam struct {
		ID int64 `json:"away_team_id"`
	} `json:"away_team"`
	HomeScore int `json:"home_score"`
	AwayScore int `json:"away_score"`
}

func TestARealMatchWithFreezeFramesHasTheScoreTheDataProviderGives(t *testing.T) {
	const matchWithOwnGoalAndShootout = 3795108

	config, err := os.ReadFile(ingestionConfig)
	if err != nil {
		t.Fatal(err)
	}

	commit := configuredCommit.FindSubmatch(config)
	if commit == nil {
		t.Fatalf("%s has no open_data_commit", ingestionConfig)
	}

	read := func(file string) []byte { return readOpenData(t, string(commit[1]), file) }

	var matches []openDataMatch
	if err := json.Unmarshal(read(euro2020Matches), &matches); err != nil {
		t.Fatal(err)
	}

	position := slices.IndexFunc(matches, func(match openDataMatch) bool { return match.ID == matchWithOwnGoalAndShootout })
	if position < 0 {
		t.Fatalf("%s has no match %d", euro2020Matches, matchWithOwnGoalAndShootout)
	}

	match := matches[position]
	file := strconv.Itoa(matchWithOwnGoalAndShootout) + ".json"
	references := domain.MatchReferences{
		HomeTeam: strconv.FormatInt(match.HomeTeam.ID, 10),
		AwayTeam: strconv.FormatInt(match.AwayTeam.ID, 10),
	}

	events, err := statsbomb.Translate(replay, references, read("events/"+file), read("three-sixty/"+file))
	if err != nil {
		t.Fatalf("Translate() = %v", errors.Join(err, errors.Unwrap(err)))
	}

	if !slices.ContainsFunc(events, func(event domain.MatchEvent) bool { return event.FreezeFrame != nil }) {
		t.Error("no event has a freeze frame")
	}

	delivered := deliver(t, events)

	scoreboard := domain.ScoreboardAt(math.MaxInt32, delivered)
	if want := (domain.Goals{Home: match.HomeScore, Away: match.AwayScore}); scoreboard.Goals != want || scoreboard.PenaltyShootout == nil {
		t.Errorf("Scoreboard = %+v with the shootout %+v, want %+v and a shootout", scoreboard.Goals, scoreboard.PenaltyShootout, want)
	}
}

func deliver(t *testing.T, events []domain.MatchEvent) []domain.MatchEvent {
	t.Helper()

	schema, err := contract.LoadFile(matchEventSchema)
	if err != nil {
		t.Fatal(err)
	}

	delivered := make([]domain.MatchEvent, len(events))

	for position, event := range events {
		content, err := json.Marshal(event)
		if err != nil {
			t.Fatal(err)
		}

		if err := schema.Decode(content, &delivered[position]); err != nil {
			t.Fatalf("event %d is outside its schema: %v", event.Index, err)
		}
	}

	return delivered
}

func readOpenData(t *testing.T, commit, file string) []byte {
	t.Helper()

	var content []byte

	testsupport.Eventually(t, readDeadline, func(ctx context.Context) error {
		request, err := http.NewRequestWithContext(ctx, http.MethodGet, openDataURL+commit+"/data/"+file, nil)
		if err != nil {
			return err
		}

		response, err := http.DefaultClient.Do(request)
		if err != nil {
			return err
		}

		defer func() { _ = response.Body.Close() }()

		if response.StatusCode != http.StatusOK {
			return fmt.Errorf("GET %s = %s", file, response.Status)
		}

		content, err = io.ReadAll(response.Body)

		return err
	})

	return content
}
