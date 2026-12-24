// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"sync"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// FakeMatchResultSource is a domain.MatchResultSource of the Matches the test finishes,
// over a catalog the test stops and starts. It implements MatchResultFixture and is
// safe for concurrent use.
type FakeMatchResultSource struct {
	availability FakeReadinessCheck
	mu           sync.Mutex
	results      map[domain.MatchID]domain.MatchResult
}

func NewFakeMatchResultSource() *FakeMatchResultSource {
	return &FakeMatchResultSource{results: map[domain.MatchID]domain.MatchResult{}}
}

// Finish makes the catalog have result as the result of match.
func (s *FakeMatchResultSource) Finish(_ *testing.T, match domain.MatchID, result domain.MatchResult) {
	s.mu.Lock()
	defer s.mu.Unlock()

	s.results[match] = result
}

// Schedule makes the catalog have match without a result.
func (s *FakeMatchResultSource) Schedule(_ *testing.T, match domain.MatchID) {
	s.mu.Lock()
	defer s.mu.Unlock()

	delete(s.results, match)
}

// Stop makes the catalog stop answering.
func (s *FakeMatchResultSource) Stop(*testing.T) { s.availability.Stop() }

// Start makes the catalog answer again.
func (s *FakeMatchResultSource) Start(*testing.T) { s.availability.Start() }

func (s *FakeMatchResultSource) Result(ctx context.Context, match domain.MatchID) (domain.MatchResult, bool, error) {
	if err := s.availability.Check(ctx); err != nil {
		return domain.MatchResult{}, false, domain.DependencyUnavailable(err)
	}

	s.mu.Lock()
	defer s.mu.Unlock()

	result, finished := s.results[match]

	return result, finished, nil
}
