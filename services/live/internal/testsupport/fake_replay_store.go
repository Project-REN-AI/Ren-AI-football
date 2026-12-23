// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"sync"
	"sync/atomic"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

var errAnswerLost = errors.New("the answer of the store was lost")

// FakeReplayStore is a domain.ReplayStore in memory, over a store the test
// stops and starts. It is safe for concurrent use.
type FakeReplayStore struct {
	FakeReadinessCheck

	clock       domain.Clock
	losesAnswer atomic.Bool
	mu          sync.Mutex
	kept        map[domain.ReplayID]domain.Replay
}

// NewFakeReplayStore returns an empty FakeReplayStore, whose Replays expire by
// clock.
func NewFakeReplayStore(clock domain.Clock) *FakeReplayStore {
	return &FakeReplayStore{clock: clock, kept: map[domain.ReplayID]domain.Replay{}}
}

// Create keeps replay.
func (s *FakeReplayStore) Create(ctx context.Context, replay domain.Replay) error {
	if err := s.Check(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	s.kept[replay.ID] = replay

	if s.losesAnswer.Load() {
		return domain.DependencyUnavailable(errAnswerLost)
	}

	return nil
}

// LoseAnswers makes the store keep the Replay of each Create and yet fail it, and
// fail everything else, until Start.
func (s *FakeReplayStore) LoseAnswers() { s.losesAnswer.Store(true) }

// Start makes the store answer again.
func (s *FakeReplayStore) Start() {
	s.losesAnswer.Store(false)
	s.FakeReadinessCheck.Start()
}

// Discard forgets the Replay with id.
func (s *FakeReplayStore) Discard(ctx context.Context, id domain.ReplayID) error {
	if err := s.answers(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	delete(s.kept, id)

	return nil
}

func (s *FakeReplayStore) answers(ctx context.Context) error {
	if s.losesAnswer.Load() {
		return errAnswerLost
	}

	return s.Check(ctx)
}

// Get returns the Replay with id unless it expired.
func (s *FakeReplayStore) Get(ctx context.Context, id domain.ReplayID) (domain.Replay, error) {
	if err := s.answers(ctx); err != nil {
		return domain.Replay{}, domain.DependencyUnavailable(err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	replay, found := s.kept[id]
	if !found || replay.Expired(s.clock.Now()) {
		return domain.Replay{}, domain.ReplayNotFound(id)
	}

	return replay, nil
}

// SaveProgress keeps the State and the Position of replay if it has the Replay.
func (s *FakeReplayStore) SaveProgress(ctx context.Context, replay domain.Replay) error {
	if err := s.answers(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	if kept, found := s.kept[replay.ID]; found {
		kept.State, kept.Position = replay.State, replay.Position
		s.kept[replay.ID] = kept
	}

	return nil
}

// Active returns the ids of the active Replays that did not expire.
func (s *FakeReplayStore) Active(ctx context.Context) ([]domain.ReplayID, error) {
	if err := s.answers(ctx); err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	var active []domain.ReplayID

	for id, replay := range s.kept {
		if replay.State.Active() && !replay.Expired(s.clock.Now()) {
			active = append(active, id)
		}
	}

	return active, nil
}

// Len returns how many Replays were kept, expired ones included.
func (s *FakeReplayStore) Len() int {
	s.mu.Lock()
	defer s.mu.Unlock()

	return len(s.kept)
}
