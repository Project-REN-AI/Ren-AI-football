// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"cmp"
	"context"
	"slices"
	"sync"
	"sync/atomic"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type eventKey struct {
	replay domain.ReplayID
	index  int
}

type keptEvent struct {
	event     domain.MatchEvent
	expiresAt time.Time
}

// FakeMatchEventStore is a domain.MatchEventStore in memory, over a store the test
// stops and starts. It is safe for concurrent use.
type FakeMatchEventStore struct {
	FakeReadinessCheck

	clock       domain.Clock
	losesAnswer atomic.Bool
	hangs       atomic.Bool
	failure     atomic.Pointer[error]
	mu          sync.Mutex
	kept        map[eventKey]keptEvent
}

// NewFakeMatchEventStore returns an empty FakeMatchEventStore, whose events
// expire by clock.
func NewFakeMatchEventStore(clock domain.Clock) *FakeMatchEventStore {
	return &FakeMatchEventStore{clock: clock, kept: map[eventKey]keptEvent{}}
}

// LoseAnswers makes the store keep the event of each Store and yet fail it, until
// Start.
func (s *FakeMatchEventStore) LoseAnswers() { s.losesAnswer.Store(true) }

// FailWith makes each Store fail with err and keep nothing, until Start.
func (s *FakeMatchEventStore) FailWith(err error) { s.failure.Store(&err) }

// Hang makes each Store answer only at the end of its context, and keep nothing,
// until Start.
func (s *FakeMatchEventStore) Hang() { s.hangs.Store(true) }

// Start makes the store answer again.
func (s *FakeMatchEventStore) Start() {
	s.hangs.Store(false)
	s.failure.Store(nil)
	s.losesAnswer.Store(false)
	s.FakeReadinessCheck.Start()
}

func (s *FakeMatchEventStore) Store(ctx context.Context, event domain.MatchEvent, expiresAt time.Time) (bool, error) {
	if err := s.Check(ctx); err != nil {
		return false, domain.DependencyUnavailable(err)
	}

	if s.hangs.Load() {
		<-ctx.Done()

		return false, domain.DependencyUnavailable(ctx.Err())
	}

	if failure := s.failure.Load(); failure != nil {
		return false, *failure
	}

	if !s.clock.Now().Before(expiresAt) {
		return false, nil
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	s.kept[eventKey{event.Replay, event.Index}] = keptEvent{event: event, expiresAt: expiresAt}

	if s.losesAnswer.Load() {
		return false, domain.DependencyUnavailable(errAnswerLost)
	}

	return true, nil
}

func (s *FakeMatchEventStore) Contains(ctx context.Context, replay domain.ReplayID, index int) (bool, error) {
	events, err := s.read(ctx, replay, func(event domain.MatchEvent) bool { return event.Index == index })

	return len(events) > 0, err
}

func (s *FakeMatchEventStore) StoredIndexes(ctx context.Context, replay domain.ReplayID) ([]int, error) {
	events, err := s.read(ctx, replay, func(domain.MatchEvent) bool { return true })

	return indexesOf(events), err
}

func (s *FakeMatchEventStore) Events(ctx context.Context, replay domain.ReplayID, first, last, limit int) ([]domain.MatchEvent, error) {
	events, err := s.read(ctx, replay, func(event domain.MatchEvent) bool { return event.Index >= first && event.Index <= last })

	return events[:min(limit, len(events))], err
}

func (s *FakeMatchEventStore) ScoreboardEvents(ctx context.Context, replay domain.ReplayID, last int) ([]domain.MatchEvent, error) {
	return s.read(ctx, replay, func(event domain.MatchEvent) bool { return event.Index <= last && event.ChangesScoreboard() })
}

func (s *FakeMatchEventStore) read(ctx context.Context, replay domain.ReplayID, wanted func(domain.MatchEvent) bool) ([]domain.MatchEvent, error) {
	if err := s.Check(ctx); err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	var events []domain.MatchEvent

	for key, kept := range s.kept {
		if key.replay == replay && s.clock.Now().Before(kept.expiresAt) && wanted(kept.event) {
			events = append(events, kept.event)
		}
	}

	slices.SortFunc(events, func(a, b domain.MatchEvent) int { return cmp.Compare(a.Index, b.Index) })

	return events, nil
}
