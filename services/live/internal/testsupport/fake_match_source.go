// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"slices"
	"sync"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type ingestedVersion struct {
	outsideSchema  bool
	untranslatable bool
	events         []EventTime
	framedEvent    int
}

// EventTime is when in the Match an event happened, and which Team scored by it, if
// any.
type EventTime struct {
	Period int
	Time   domain.PeriodTime
	Goal   domain.Side
}

var errNoContent = errors.New("the version has no content")

const firstPlayer = "920000001"

type fakeMatch struct {
	linked       bool
	references   domain.MatchReferences
	events       []ingestedVersion
	freezeFrames []ingestedVersion
}

// FakeMatchSource is a domain.MatchSource of the Matches the test links and
// ingests, over a catalog and an ingestion the test stops and starts. Every
// event of its Matches starts a period, or is a goal. It implements MatchSourceFixture and is
// safe for concurrent use.
type FakeMatchSource struct {
	availability FakeReadinessCheck
	mu           sync.Mutex
	matches      map[domain.MatchID]*fakeMatch
}

// NewFakeMatchSource returns a FakeMatchSource without Matches.
func NewFakeMatchSource() *FakeMatchSource {
	return &FakeMatchSource{matches: map[domain.MatchID]*fakeMatch{}}
}

// Link gives match a Match Link, in which the catalog knows as player whom its
// first event is of.
func (s *FakeMatchSource) Link(_ *testing.T, match domain.MatchID, player domain.PlayerID) {
	s.change(match, func(m *fakeMatch) {
		m.linked = true
		m.references = domain.MatchReferences{HomeTeam: "1", AwayTeam: "2", Players: map[string]domain.PlayerID{firstPlayer: player}}
	})
}

// IngestEvents ingests a new version of the events of match, with count events,
// all at the start of the Match.
func (s *FakeMatchSource) IngestEvents(t *testing.T, match domain.MatchID, count int) {
	s.IngestEventsAt(t, match, slices.Repeat([]EventTime{{Period: 1}}, count)...)
}

// IngestEventsAt ingests a new version of the events of match, one at each of times.
func (s *FakeMatchSource) IngestEventsAt(_ *testing.T, match domain.MatchID, times ...EventTime) {
	s.change(match, func(m *fakeMatch) { m.events = append(m.events, ingestedVersion{events: times}) })
}

// IngestFreezeFrames ingests a new version of the freeze frames of match, with
// one alone, of its event of index.
func (s *FakeMatchSource) IngestFreezeFrames(_ *testing.T, match domain.MatchID, index int) {
	s.change(match, func(m *fakeMatch) { m.freezeFrames = append(m.freezeFrames, ingestedVersion{framedEvent: index}) })
}

// IngestFreezeFramesOfNoEvent ingests a new version of the freeze frames of match
// with none of its events.
func (s *FakeMatchSource) IngestFreezeFramesOfNoEvent(_ *testing.T, match domain.MatchID) {
	s.change(match, func(m *fakeMatch) { m.freezeFrames = append(m.freezeFrames, ingestedVersion{}) })
}

// IngestEventsOutsideSchema ingests a new version of the events of match that
// does not pass its schema.
func (s *FakeMatchSource) IngestEventsOutsideSchema(_ *testing.T, match domain.MatchID) {
	s.change(match, func(m *fakeMatch) { m.events = append(m.events, ingestedVersion{outsideSchema: true}) })
}

// IngestUnknownEventType ingests a new version of the events of match with one
// of a type nobody knows.
func (s *FakeMatchSource) IngestUnknownEventType(_ *testing.T, match domain.MatchID) {
	s.change(match, func(m *fakeMatch) { m.events = append(m.events, ingestedVersion{untranslatable: true}) })
}

// SpoilEvents makes every version ingested of the events of match one that no
// longer translates.
func (s *FakeMatchSource) SpoilEvents(_ *testing.T, match domain.MatchID) {
	s.change(match, func(m *fakeMatch) {
		for i := range m.events {
			m.events[i].untranslatable = true
		}
	})
}

// Stop makes the catalog and the ingestion stop answering.
func (s *FakeMatchSource) Stop(*testing.T) { s.availability.Stop() }

// Start makes the catalog and the ingestion answer again.
func (s *FakeMatchSource) Start(*testing.T) { s.availability.Start() }

func (s *FakeMatchSource) change(match domain.MatchID, change func(*fakeMatch)) {
	s.mu.Lock()
	defer s.mu.Unlock()

	if s.matches[match] == nil {
		s.matches[match] = &fakeMatch{}
	}

	change(s.matches[match])
}

func (s *FakeMatchSource) linked(ctx context.Context, match domain.MatchID) (*fakeMatch, error) {
	if err := s.availability.Check(ctx); err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	found := s.matches[match]
	if found == nil || !found.linked {
		return nil, domain.MatchNotReplayable("The Match has no Match Link in force.")
	}

	return found, nil
}

// LatestReading returns the last versions ingested of match and its references.
func (s *FakeMatchSource) LatestReading(ctx context.Context, match domain.MatchID) (domain.MatchReading, error) {
	s.mu.Lock()
	defer s.mu.Unlock()

	found, err := s.linked(ctx, match)
	if err != nil {
		return domain.MatchReading{}, err
	}

	latest := len(found.events)
	if latest == 0 || found.events[latest-1].outsideSchema {
		return domain.MatchReading{}, domain.MatchNotReplayable("The Match has no ingested events that follow their schema.")
	}

	versions := domain.MatchVersions{
		Events: domain.RawRecordVersion{RawRecord: string(match), Version: int64(latest)},
	}
	if frames := len(found.freezeFrames); frames > 0 {
		versions.FreezeFrames = &domain.RawRecordVersion{RawRecord: "3a9d2b5f-7c4e-5f80-8b2c-4d6e8f0a2b3c", Version: int64(frames)}
	}

	return domain.MatchReading{Versions: versions, References: found.references}, nil
}

// MatchEvents returns the events ingested in the versions of reading.
func (s *FakeMatchSource) MatchEvents(ctx context.Context, replay domain.ReplayID, reading domain.MatchReading) ([]domain.MatchEvent, error) {
	s.mu.Lock()
	defer s.mu.Unlock()

	if err := s.availability.Check(ctx); err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	var match fakeMatch
	if found := s.matches[domain.MatchID(reading.Versions.Events.RawRecord)]; found != nil {
		match = *found
	}

	ingested, err := versionOf(match.events, &reading.Versions.Events)
	if err != nil {
		return nil, err
	}

	frames, err := versionOf(match.freezeFrames, reading.Versions.FreezeFrames)
	if err != nil {
		return nil, err
	}

	if ingested.untranslatable {
		return nil, domain.MatchNotReplayable("Event 1 of the Match has an unknown type.")
	}

	if len(ingested.events) == 0 {
		return nil, domain.MatchNotReplayable("The Match has no events.")
	}

	events := make([]domain.MatchEvent, 0, len(ingested.events))
	for i, at := range ingested.events {
		events = append(events, domain.MatchEvent{
			Replay: replay, Index: i + 1, TotalEvents: len(ingested.events), Period: at.Period, PeriodTime: at.Time,
			Type: domain.EventPeriodStart, Team: domain.SideHome,
		})

		if at.Goal != "" {
			events[i].Type, events[i].Team = domain.EventOwnGoalFor, at.Goal
		}
	}

	events[0].Player = &domain.Player{ID: reading.References.Players[firstPlayer], Name: "Ana Alves"}

	if framed := frames.framedEvent; framed > 0 && framed <= len(events) {
		events[framed-1].FreezeFrame = &domain.FreezeFrame{VisibleArea: []domain.Location{}, Players: []domain.FramedPlayer{}}
	}

	return events, nil
}

func versionOf(ingested []ingestedVersion, version *domain.RawRecordVersion) (ingestedVersion, error) {
	if version == nil {
		return ingestedVersion{}, nil
	}

	if version.Version < 1 || version.Version > int64(len(ingested)) {
		return ingestedVersion{}, domain.DependencyUnavailable(errNoContent)
	}

	return ingested[version.Version-1], nil
}
