// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package cassandra

import (
	"context"
	"encoding/json/v2"
	"fmt"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	upsertEvent = `INSERT INTO live.match_events (replay, event_index, changes_scoreboard, event) VALUES (?, ?, ?, ?) USING TTL ?`
	countEvent  = `SELECT COUNT(*) FROM live.match_events WHERE replay = ? AND event_index = ?`
	selectIndex = `SELECT event_index FROM live.match_events WHERE replay = ?`
	selectRange = `SELECT event FROM live.match_events WHERE replay = ? AND event_index >= ? AND event_index <= ? LIMIT ?`

	// Filtering reads one partition only, so it needs no index:
	// https://cassandra.apache.org/doc/5.0/cassandra/developing/cql/dml.html#allow-filtering
	selectScoreboard = `SELECT event FROM live.match_events
		WHERE replay = ? AND event_index <= ? AND changes_scoreboard = true ALLOW FILTERING`
)

// MatchEventStore is the MatchEventStore port over a table with one partition
// per Replay and one row per index, which the cluster drops when the Replay
// expires. See ADR-0030.
type MatchEventStore struct {
	session *Session
	clock   domain.Clock
}

// NewMatchEventStore returns the MatchEventStore over session. clock tells how
// long a Replay still has.
func NewMatchEventStore(session *Session, clock domain.Clock) *MatchEventStore {
	return &MatchEventStore{session: session, clock: clock}
}

func (s *MatchEventStore) Store(ctx context.Context, event domain.MatchEvent, expiresAt time.Time) (bool, error) {
	content, err := json.Marshal(event)
	if err != nil {
		return false, fmt.Errorf("encode event %d: %w", event.Index, err)
	}

	session, err := s.session.open(ctx)
	if err != nil {
		return false, domain.DependencyUnavailable(err)
	}

	// In Cassandra a TTL of 0 means that the row never expires:
	// https://cassandra.apache.org/doc/5.0/cassandra/developing/cql/dml.html#upsert-parameters
	left := secondsUntil(expiresAt, s.clock.Now())
	if left <= 0 {
		return false, nil
	}

	if err := session.Query(upsertEvent, string(event.Replay), event.Index, event.ChangesScoreboard(), string(content), left).
		ExecContext(ctx); err != nil {
		return false, domain.DependencyUnavailable(err)
	}

	return true, nil
}

func (s *MatchEventStore) Contains(ctx context.Context, replay domain.ReplayID, index int) (bool, error) {
	session, err := s.session.open(ctx)
	if err != nil {
		return false, domain.DependencyUnavailable(err)
	}

	var rows int
	if err := session.Query(countEvent, string(replay), index).ScanContext(ctx, &rows); err != nil {
		return false, domain.DependencyUnavailable(err)
	}

	return rows > 0, nil
}

func (s *MatchEventStore) StoredIndexes(ctx context.Context, replay domain.ReplayID) ([]int, error) {
	return readColumn[int](ctx, s.session, selectIndex, string(replay))
}

func (s *MatchEventStore) Events(ctx context.Context, replay domain.ReplayID, first, last, limit int) ([]domain.MatchEvent, error) {
	return s.read(ctx, selectRange, string(replay), first, last, limit)
}

func (s *MatchEventStore) ScoreboardEvents(ctx context.Context, replay domain.ReplayID, last int) ([]domain.MatchEvent, error) {
	return s.read(ctx, selectScoreboard, string(replay), last)
}

func (s *MatchEventStore) read(ctx context.Context, query string, values ...any) ([]domain.MatchEvent, error) {
	contents, err := readColumn[string](ctx, s.session, query, values...)
	if err != nil {
		return nil, err
	}

	events := make([]domain.MatchEvent, len(contents))
	for position, content := range contents {
		if err := json.Unmarshal([]byte(content), &events[position]); err != nil {
			return nil, fmt.Errorf("decode a stored event: %w", err)
		}
	}

	return events, nil
}

func readColumn[T any](ctx context.Context, on *Session, query string, values ...any) ([]T, error) {
	session, err := on.open(ctx)
	if err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	var (
		column []T
		value  T
		rows   = session.Query(query, values...).IterContext(ctx)
	)

	for rows.Scan(&value) {
		column = append(column, value)
	}

	if err := rows.Close(); err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	return column, nil
}
