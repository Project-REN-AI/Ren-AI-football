// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package cassandra

import (
	"context"
	"errors"
	"math"
	"time"

	gocql "github.com/apache/cassandra-gocql-driver/v2"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	insertReplay = `INSERT INTO live.replays (id, match, state, total_events, events_raw_record, events_version,
		freeze_frames_raw_record, freeze_frames_version, home_team, away_team, players, created_at, expires_at)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) USING TTL ?`
	selectReplay = `SELECT match, state, total_events, events_raw_record, events_version,
		freeze_frames_raw_record, freeze_frames_version, home_team, away_team, players, created_at, expires_at FROM live.replays WHERE id = ?`
)

// ReplayStore is the ReplayStore port over a table whose rows the cluster
// drops when the Replay expires.
type ReplayStore struct {
	session *Session
	clock   domain.Clock
}

// NewReplayStore returns the ReplayStore over session. clock tells how long a
// Replay still has.
func NewReplayStore(session *Session, clock domain.Clock) *ReplayStore {
	return &ReplayStore{session: session, clock: clock}
}

// Create inserts the row of replay with the time it still has.
func (s *ReplayStore) Create(ctx context.Context, replay domain.Replay) error {
	remaining := replay.ExpiresAt.Sub(s.clock.Now())
	if remaining <= 0 {
		return nil
	}

	session, err := s.session.open(ctx)
	if err != nil {
		return domain.DependencyUnavailable(err)
	}

	var (
		freezeFramesRecord  *string
		freezeFramesVersion *int64
	)
	if frames := replay.Reading.Versions.FreezeFrames; frames != nil {
		freezeFramesRecord, freezeFramesVersion = &frames.RawRecord, &frames.Version
	}

	if err := session.Query(insertReplay, string(replay.ID), string(replay.Match), string(replay.State), replay.TotalEvents,
		replay.Reading.Versions.Events.RawRecord, replay.Reading.Versions.Events.Version, freezeFramesRecord, freezeFramesVersion,
		replay.Reading.References.HomeTeam, replay.Reading.References.AwayTeam, convertValues[string](replay.Reading.References.Players),
		replay.CreatedAt, replay.ExpiresAt, int(math.Ceil(remaining.Seconds()))).ExecContext(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	return nil
}

// Get reads the row of the Replay with id.
func (s *ReplayStore) Get(ctx context.Context, id domain.ReplayID) (domain.Replay, error) {
	session, err := s.session.open(ctx)
	if err != nil {
		return domain.Replay{}, domain.DependencyUnavailable(err)
	}

	var (
		match, state, eventsRecord string
		eventsVersion              int64
		freezeFramesRecord         *string
		freezeFramesVersion        *int64
		totalEvents                int
		homeTeam, awayTeam         string
		players                    map[string]string
		createdAt, expiresAt       time.Time
	)

	err = session.Query(selectReplay, string(id)).ScanContext(ctx, &match, &state, &totalEvents, &eventsRecord, &eventsVersion,
		&freezeFramesRecord, &freezeFramesVersion, &homeTeam, &awayTeam, &players, &createdAt, &expiresAt)
	if errors.Is(err, gocql.ErrNotFound) {
		return domain.Replay{}, domain.ReplayNotFound(id)
	}

	if err != nil {
		return domain.Replay{}, domain.DependencyUnavailable(err)
	}

	replay := domain.Replay{
		ID:          id,
		Match:       domain.MatchID(match),
		State:       domain.ReplayState(state),
		TotalEvents: totalEvents,
		Reading: domain.MatchReading{
			Versions:   domain.MatchVersions{Events: domain.RawRecordVersion{RawRecord: eventsRecord, Version: eventsVersion}},
			References: domain.MatchReferences{HomeTeam: homeTeam, AwayTeam: awayTeam, Players: convertValues[domain.PlayerID](players)},
		},
		CreatedAt: createdAt.UTC(),
		ExpiresAt: expiresAt.UTC(),
	}
	if freezeFramesRecord != nil && freezeFramesVersion != nil {
		replay.Reading.Versions.FreezeFrames = &domain.RawRecordVersion{RawRecord: *freezeFramesRecord, Version: *freezeFramesVersion}
	}

	return replay, nil
}

func convertValues[To, From ~string](values map[string]From) map[string]To {
	if len(values) == 0 {
		return nil
	}

	converted := make(map[string]To, len(values))
	for key, value := range values {
		converted[key] = To(value)
	}

	return converted
}
