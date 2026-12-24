// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"errors"
	"reflect"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	match  domain.MatchID  = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d"
	player domain.PlayerID = "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d"
)

func TestCreateKeepsAReplayOfTheLatestReadingForOneDay(t *testing.T) {
	t.Parallel()

	replays, matches, store := newReplays()
	matches.Link(t, match, player)
	matches.IngestEvents(t, match, 3)
	matches.IngestFreezeFrames(t, match)

	reading, err := matches.LatestReading(t.Context(), match)
	if err != nil {
		t.Fatal(err)
	}

	createdAt := time.Date(2026, 12, 23, 18, 30, 0, 123_000_000, time.UTC)
	want := domain.Replay{
		ID:          "00000000-0000-4000-8000-000000000001",
		Match:       match,
		State:       domain.ReplayPlaying,
		Speed:       10,
		TotalEvents: 3,
		Reading:     reading,
		CreatedAt:   createdAt,
		ExpiresAt:   createdAt.Add(24 * time.Hour),
	}

	if got, err := replays.Create(t.Context(), match, 10); err != nil || !reflect.DeepEqual(got, want) {
		t.Errorf("Create() = %+v, %v, want %+v", got, err, want)
	}

	matches.IngestEvents(t, match, 9)
	matches.Link(t, match, "6f708192-a3b4-45c6-97d8-f90a1b2c3d4e")

	if got, err := replays.Get(t.Context(), want.ID); err != nil || !reflect.DeepEqual(got, want) {
		t.Errorf("Get() after the Match changed = %+v, %v, want still %+v", got, err, want)
	}

	if kept := store.Len(); kept != 1 {
		t.Errorf("%d Replays were kept, want 1", kept)
	}
}

func TestCreateKeepsNothingWhenTheMatchCannotBeReplayed(t *testing.T) {
	t.Parallel()

	replays, matches, store := newReplays()
	matches.Link(t, match, player)
	matches.IngestUnknownEventType(t, match)

	_, err := replays.Create(t.Context(), match, domain.RealTime)

	var refused *domain.DomainError
	if !errors.As(err, &refused) || refused.Code() != domain.MatchNotReplayableCode || store.Len() != 0 {
		t.Errorf("Create() = %v with %d Replays kept, want %s and none", err, store.Len(), domain.MatchNotReplayableCode)
	}
}

func TestReplayable(t *testing.T) {
	t.Parallel()

	replays, matches, _ := newReplays()

	if got, err := replays.Replayable(t.Context(), match); got || err != nil {
		t.Errorf("Replayable() of a Match that is not linked = %v, %v, want false", got, err)
	}

	matches.Link(t, match, player)
	matches.IngestEvents(t, match, 1)

	if got, err := replays.Replayable(t.Context(), match); !got || err != nil {
		t.Errorf("Replayable() of a linked Match with events = %v, %v, want true", got, err)
	}

	matches.Stop(t)

	if got, err := replays.Replayable(t.Context(), match); got || err == nil {
		t.Errorf("Replayable() with the source out = %v, %v, want an error", got, err)
	}
}

func TestOnlyALowercaseUUIDIsAnID(t *testing.T) {
	t.Parallel()

	for text, want := range map[string]bool{
		string(match):                          true,
		"":                                     false,
		"x" + string(match):                    false,
		string(match) + "x":                    false,
		string(match) + "\n":                   false,
		"9A8B7C6D-5E4F-4A3B-8C2D-1E0F9A8B7C6D": false,
		"9a8b7c6d5e4f4a3b8c2d1e0f9a8b7c6d":     false,
		"{" + string(match) + "}":              false,
	} {
		if _, valid := domain.ParseMatchID(text); valid != want {
			t.Errorf("ParseMatchID(%q) = %v, want %v", text, valid, want)
		}

		if _, valid := domain.ParseReplayID(text); valid != want {
			t.Errorf("ParseReplayID(%q) = %v, want %v", text, valid, want)
		}
	}
}

func newReplays() (*domain.Replays, *testsupport.FakeMatchSource, *testsupport.FakeReplayStore) {
	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 30, 0, 123_456_789, time.UTC))
	matches, store := testsupport.NewFakeMatchSource(), testsupport.NewFakeReplayStore(clock)

	return domain.NewReplays(matches, store, testsupport.NewFakeMatchEventStore(clock), clock, &testsupport.FakeReplayIDGenerator{}, domain.ReplayPlayer{Start: func(domain.ReplayID) {}, Discard: func(domain.ReplayID) {}}), matches, store
}
