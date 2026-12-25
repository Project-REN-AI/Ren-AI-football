// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"reflect"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// MatchSourceFixture is what a test changes in the catalog and in the ingestion
// behind a domain.MatchSource, as FakeMatchSource documents each method.
type MatchSourceFixture interface {
	Link(t *testing.T, match domain.MatchID, player domain.PlayerID)
	IngestEvents(t *testing.T, match domain.MatchID, count int)
	IngestFreezeFrames(t *testing.T, match domain.MatchID, index int)
	IngestFreezeFramesOfNoEvent(t *testing.T, match domain.MatchID)
	IngestEventsOutsideSchema(t *testing.T, match domain.MatchID)
	IngestUnknownEventType(t *testing.T, match domain.MatchID)
	Stop(t *testing.T)
	Start(t *testing.T)
}

const (
	contractReplay domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"
	knownPlayer    domain.PlayerID = "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d"
	relinkedPlayer domain.PlayerID = "6f708192-a3b4-45c6-97d8-f90a1b2c3d4e"
)

// MatchSourceContract runs the behaviour every domain.MatchSource keeps as
// subtests of t, one after the other, against the same source, whose catalog and
// ingestion fixture changes.
func MatchSourceContract(t *testing.T, source domain.MatchSource, fixture MatchSourceFixture) {
	t.Helper()

	t.Run("gives every event of the latest version, by index, as events of the Replay", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000001"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestEvents(t, match, 3)

		reading := latestReading(t, source, match)
		if reading.Versions.Events.Version != 1 || reading.Versions.FreezeFrames != nil {
			t.Errorf("LatestReading() = %+v, want version 1 of the events alone", reading)
		}

		events := matchEvents(t, source, reading)
		if len(events) != 3 {
			t.Fatalf("MatchEvents() gave %d events, want 3", len(events))
		}

		for position, event := range events {
			if event.Index != position+1 || event.TotalEvents != 3 || event.Replay != contractReplay {
				t.Errorf("event %d = %+v, want index %d of 3 of Replay %s", position, event, position+1, contractReplay)
			}
		}
	})

	t.Run("gives the freeze frames of a Match that has them", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000002"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestEvents(t, match, 2)
		fixture.IngestFreezeFrames(t, match, 2)

		reading := latestReading(t, source, match)
		if reading.Versions.FreezeFrames == nil || reading.Versions.FreezeFrames.Version != 1 {
			t.Fatalf("LatestReading() = %+v, want version 1 of the freeze frames", reading)
		}

		if events := matchEvents(t, source, reading); events[0].FreezeFrame != nil || events[1].FreezeFrame == nil {
			t.Errorf("MatchEvents() = %+v, want a freeze frame only in the second event", events)
		}
	})

	t.Run("gives the same events of a version after a new one comes", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000003"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestEvents(t, match, 2)

		first := latestReading(t, source, match)
		before := matchEvents(t, source, first)

		fixture.IngestEvents(t, match, 5)
		fixture.IngestFreezeFrames(t, match, 1)

		if after := matchEvents(t, source, first); !reflect.DeepEqual(after, before) {
			t.Errorf("MatchEvents() of the first version = %+v, want still %+v", after, before)
		}

		second := latestReading(t, source, match)
		if got := len(matchEvents(t, source, second)); second.Versions.Events.Version != 2 || got != 5 {
			t.Errorf("version %d has %d events, want version 2 with 5", second.Versions.Events.Version, got)
		}
	})

	t.Run("gives the same events of a reading after the catalog links the Match again", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000009"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestEvents(t, match, 2)

		first := latestReading(t, source, match)
		before := matchEvents(t, source, first)

		fixture.Link(t, match, relinkedPlayer)

		if after := matchEvents(t, source, first); !reflect.DeepEqual(after, before) || after[0].Player == nil || after[0].Player.ID != knownPlayer {
			t.Errorf("MatchEvents() of the first reading = %+v, want still %+v, of Player %s", after, before, knownPlayer)
		}

		if after := matchEvents(t, source, latestReading(t, source, match)); after[0].Player == nil || after[0].Player.ID != relinkedPlayer {
			t.Errorf("MatchEvents() of a new reading = %+v, want Player %s", after, relinkedPlayer)
		}
	})

	t.Run("gives the events without freeze frames when these are of no event", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000010"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestEvents(t, match, 1)
		fixture.IngestFreezeFramesOfNoEvent(t, match)

		if events := matchEvents(t, source, latestReading(t, source, match)); len(events) != 1 || events[0].FreezeFrame != nil {
			t.Errorf("MatchEvents() = %+v, want one event without a freeze frame", events)
		}
	})

	t.Run("refuses a Match that is not linked", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000004"

		_, err := source.LatestReading(t.Context(), match)
		expectCode(t, err, domain.MatchNotReplayableCode)
	})

	t.Run("refuses a Match without events", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000005"

		fixture.Link(t, match, knownPlayer)

		_, err := source.LatestReading(t.Context(), match)
		expectCode(t, err, domain.MatchNotReplayableCode)
	})

	t.Run("refuses a Match whose file of events has none, with or without freeze frames", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000011"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestEvents(t, match, 0)

		_, err := source.MatchEvents(t.Context(), contractReplay, latestReading(t, source, match))
		expectCode(t, err, domain.MatchNotReplayableCode)

		fixture.IngestFreezeFrames(t, match, 1)

		_, err = source.MatchEvents(t.Context(), contractReplay, latestReading(t, source, match))
		expectCode(t, err, domain.MatchNotReplayableCode)
	})

	t.Run("is unavailable when a version of the reading has no content", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000012"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestEvents(t, match, 1)
		fixture.IngestFreezeFrames(t, match, 1)

		withoutEvents, withoutFreezeFrames := latestReading(t, source, match), latestReading(t, source, match)
		withoutEvents.Versions.Events.Version++
		withoutFreezeFrames.Versions.FreezeFrames.Version++

		for _, reading := range []domain.MatchReading{withoutEvents, withoutFreezeFrames} {
			_, err := source.MatchEvents(t.Context(), contractReplay, reading)
			expectCode(t, err, domain.DependencyUnavailableCode)
		}
	})

	t.Run("refuses a Match whose events are outside their schema", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000006"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestEventsOutsideSchema(t, match)

		_, err := source.LatestReading(t.Context(), match)
		expectCode(t, err, domain.MatchNotReplayableCode)
	})

	t.Run("refuses a Match with an event of an unknown type", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000007"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestUnknownEventType(t, match)

		_, err := source.MatchEvents(t.Context(), contractReplay, latestReading(t, source, match))
		expectCode(t, err, domain.MatchNotReplayableCode)
	})

	t.Run("is unavailable while what holds the Match is out", func(t *testing.T) {
		const match domain.MatchID = "10000000-0000-4000-8000-000000000008"

		fixture.Link(t, match, knownPlayer)
		fixture.IngestEvents(t, match, 1)

		reading := latestReading(t, source, match)

		fixture.Stop(t)

		_, err := source.LatestReading(t.Context(), match)
		expectCode(t, err, domain.DependencyUnavailableCode)

		_, err = source.MatchEvents(t.Context(), contractReplay, reading)
		expectCode(t, err, domain.DependencyUnavailableCode)

		fixture.Start(t)

		matchEvents(t, source, latestReading(t, source, match))
	})
}

func latestReading(t *testing.T, source domain.MatchSource, match domain.MatchID) domain.MatchReading {
	t.Helper()

	reading, err := source.LatestReading(t.Context(), match)
	if err != nil {
		t.Fatalf("LatestReading(%s) = %v", match, err)
	}

	return reading
}

func matchEvents(t *testing.T, source domain.MatchSource, reading domain.MatchReading) []domain.MatchEvent {
	t.Helper()

	events, err := source.MatchEvents(t.Context(), contractReplay, reading)
	if err != nil {
		t.Fatalf("MatchEvents() = %v", err)
	}

	return events
}
