// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"sync"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// FakeReplayStore is a domain.ReplayStore in memory, over a store the test
// stops and starts. It is safe for concurrent use.
type FakeReplayStore struct {
	FakeReadinessCheck

	clock domain.Clock
	mu    sync.Mutex
	kept  map[domain.ReplayID]domain.Replay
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

	return nil
}

// Get returns the Replay with id unless it expired.
func (s *FakeReplayStore) Get(ctx context.Context, id domain.ReplayID) (domain.Replay, error) {
	if err := s.Check(ctx); err != nil {
		return domain.Replay{}, domain.DependencyUnavailable(err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	replay, found := s.kept[id]
	if !found || !s.clock.Now().Before(replay.ExpiresAt) {
		return domain.Replay{}, domain.ReplayNotFound(id)
	}

	return replay, nil
}

// Len returns how many Replays were kept, expired ones included.
func (s *FakeReplayStore) Len() int {
	s.mu.Lock()
	defer s.mu.Unlock()

	return len(s.kept)
}
