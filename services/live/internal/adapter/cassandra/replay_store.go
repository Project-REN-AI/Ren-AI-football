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
	insertReplay = `INSERT INTO live.replays (id, match, state, speed, position, total_events, events_raw_record, events_version,
		freeze_frames_raw_record, freeze_frames_version, home_team, away_team, players, created_at, expires_at, pause_requested,
		has_freeze_frames)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) USING TTL ?`
	selectReplay = `SELECT match, state, speed, position, total_events, events_raw_record, events_version,
		freeze_frames_raw_record, freeze_frames_version, home_team, away_team, players, created_at, expires_at, pause_requested,
		has_freeze_frames FROM live.replays WHERE id = ?`
	updateProgress  = `UPDATE live.replays USING TTL ? SET state = ?, position = ?, speed = ?, pause_requested = ? WHERE id = ?`
	deleteReplay    = `DELETE FROM live.replays WHERE id = ?`
	selectStandings = `SELECT id, state, expires_at FROM live.replays`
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
	now := s.clock.Now()
	if replay.Expired(now) {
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

	if err := session.Query(insertReplay, string(replay.ID), string(replay.Match), string(replay.State), int(replay.Speed),
		replay.Position, replay.TotalEvents,
		replay.Reading.Versions.Events.RawRecord, replay.Reading.Versions.Events.Version, freezeFramesRecord, freezeFramesVersion,
		replay.Reading.References.HomeTeam, replay.Reading.References.AwayTeam, convertValues[string](replay.Reading.References.Players),
		replay.CreatedAt, replay.ExpiresAt, replay.PauseRequested, replay.HasFreezeFrames, secondsUntil(replay.ExpiresAt, now)).ExecContext(ctx); err != nil {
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
		speed                      *int
		position                   int
		eventsVersion              int64
		freezeFramesRecord         *string
		freezeFramesVersion        *int64
		totalEvents                int
		homeTeam, awayTeam         string
		players                    map[string]string
		createdAt, expiresAt       time.Time
		pauseRequested             bool
		hasFreezeFrames            *bool
	)

	err = session.Query(selectReplay, string(id)).ScanContext(ctx, &match, &state, &speed, &position, &totalEvents, &eventsRecord, &eventsVersion,
		&freezeFramesRecord, &freezeFramesVersion, &homeTeam, &awayTeam, &players, &createdAt, &expiresAt, &pauseRequested, &hasFreezeFrames)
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
		Speed:       domain.RealTime,
		Position:    position,
		TotalEvents: totalEvents,
		Reading: domain.MatchReading{
			Versions:   domain.MatchVersions{Events: domain.RawRecordVersion{RawRecord: eventsRecord, Version: eventsVersion}},
			References: domain.MatchReferences{HomeTeam: homeTeam, AwayTeam: awayTeam, Players: convertValues[domain.PlayerID](players)},
		},
		CreatedAt: createdAt.UTC(),
		ExpiresAt: expiresAt.UTC(),

		PauseRequested:  pauseRequested,
		HasFreezeFrames: hasFreezeFrames,
	}
	if replay.Expired(s.clock.Now()) {
		return domain.Replay{}, domain.ReplayNotFound(id)
	}

	if speed != nil {
		replay.Speed = domain.Speed(*speed)
	}

	if freezeFramesRecord != nil && freezeFramesVersion != nil {
		replay.Reading.Versions.FreezeFrames = &domain.RawRecordVersion{RawRecord: *freezeFramesRecord, Version: *freezeFramesVersion}
	}

	return replay, nil
}

// Discard deletes the row of the Replay with id. The DELETE is newer than the
// INSERT of a Create that failed, so it prevails even over one applied after it:
// https://cassandra.apache.org/doc/5.0/cassandra/architecture/dynamo.html
func (s *ReplayStore) Discard(ctx context.Context, id domain.ReplayID) error {
	session, err := s.session.open(ctx)
	if err != nil {
		return domain.DependencyUnavailable(err)
	}

	if err := session.Query(deleteReplay, string(id)).ExecContext(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	return nil
}

func (s *ReplayStore) SaveProgress(ctx context.Context, replay domain.Replay) error {
	now := s.clock.Now()
	if replay.Expired(now) {
		return nil
	}

	session, err := s.session.open(ctx)
	if err != nil {
		return domain.DependencyUnavailable(err)
	}

	if err := session.Query(updateProgress, secondsUntil(replay.ExpiresAt, now), string(replay.State), replay.Position,
		int(replay.Speed), replay.PauseRequested, string(replay.ID)).ExecContext(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	return nil
}

func (s *ReplayStore) Standings(ctx context.Context) ([]domain.ReplayStanding, error) {
	session, err := s.session.open(ctx)
	if err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	var (
		standings []domain.ReplayStanding
		id, state string
		expiresAt time.Time
		now       = s.clock.Now()
		rows      = session.Query(selectStandings).IterContext(ctx)
	)

	for rows.Scan(&id, &state, &expiresAt) {
		if now.Before(expiresAt) {
			standings = append(standings, domain.ReplayStanding{ID: domain.ReplayID(id), State: domain.ReplayState(state), ExpiresAt: expiresAt.UTC()})
		}
	}

	if err := rows.Close(); err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	return standings, nil
}

func secondsUntil(instant, now time.Time) int {
	return int(math.Ceil(instant.Sub(now).Seconds()))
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
