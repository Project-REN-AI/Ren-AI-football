// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"context"
	"errors"
	"maps"
	"slices"
	"sync"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

type limited struct {
	clock   *testsupport.FakeClock
	matches *testsupport.FakeMatchSource
	store   *testsupport.FakeReplayStore
	roster  *domain.Roster
	replays *domain.Replays
}

func newLimited(most int) *limited {
	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 30, 0, 123_456_789, time.UTC))
	stage := &limited{clock: clock, matches: testsupport.NewFakeMatchSource(), store: testsupport.NewFakeReplayStore(clock)}
	stage.restart(most, stage.store)

	return stage
}

func (l *limited) restart(most int, store domain.ReplayStore) {
	l.roster = domain.NewRoster(store, l.clock, most)
	l.replays = domain.NewReplays(l.matches, store, testsupport.NewFakeMatchEventStore(l.clock), l.clock, &testsupport.FakeReplayIDGenerator{}, l.roster,
		domain.ReplayPlayer{Start: func(domain.ReplayID) {}, Discard: func(domain.ReplayID) {}})
}

func (l *limited) link(t *testing.T) *limited {
	t.Helper()
	l.matches.Link(t, match, player)
	l.matches.IngestEvents(t, match, 1)

	return l
}

func (l *limited) create(ctx context.Context) error {
	_, err := l.replays.Create(ctx, match, domain.RealTime)

	return err
}

func (l *limited) keep(t *testing.T, id domain.ReplayID, state domain.ReplayState, lifetime time.Duration) {
	t.Helper()

	if err := l.store.Create(t.Context(), domain.Replay{ID: id, State: state, ExpiresAt: l.clock.Now().Add(lifetime)}); err != nil {
		t.Fatal(err)
	}
}

func codeOf(err error) domain.ProblemCode {
	var refused *domain.DomainError
	if errors.As(err, &refused) {
		return refused.Code()
	}

	return ""
}

func assertCode(t *testing.T, err error, want domain.ProblemCode) {
	t.Helper()

	if got := codeOf(err); got != want {
		t.Errorf("error = %v with the code %q, want %q", err, got, want)
	}
}

func assertCreated(t *testing.T, err error) {
	t.Helper()

	if err != nil {
		t.Errorf("Create() = %v, want a Replay", err)
	}
}

type slowSource struct {
	domain.MatchSource

	answer chan struct{}
}

func (s slowSource) LatestReading(ctx context.Context, id domain.MatchID) (domain.MatchReading, error) {
	<-s.answer

	return s.MatchSource.LatestReading(ctx, id)
}

func TestSimultaneousCreationsNeverPassTheLimit(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		const (
			most     = 10
			creators = 50
		)

		stage := newLimited(most).link(t)
		slow := slowSource{MatchSource: stage.matches, answer: make(chan struct{})}
		replays := domain.NewReplays(slow, stage.store, testsupport.NewFakeMatchEventStore(stage.clock), stage.clock, &testsupport.FakeReplayIDGenerator{},
			stage.roster, domain.ReplayPlayer{Start: func(domain.ReplayID) {}})
		results := make([]error, creators)

		var creating sync.WaitGroup

		for i := range creators {
			creating.Go(func() { _, results[i] = replays.Create(t.Context(), match, domain.RealTime) })
		}

		synctest.Wait()

		if counts := stage.roster.CountByState(); counts[domain.ReplayPaused] != 0 {
			t.Errorf("CountByState() = %v with every Replay still being created, want none", counts)
		}

		close(slow.answer)
		creating.Wait()

		codes := map[domain.ProblemCode]int{}
		for _, err := range results {
			codes[codeOf(err)]++
		}

		if want := map[domain.ProblemCode]int{"": most, domain.TooManyReplaysCode: creators - most}; !maps.Equal(codes, want) || stage.store.Len() != most {
			t.Errorf("the creations gave %v and %d Replays were kept, want %v and %d", codes, stage.store.Len(), want, most)
		}
	})
}

func TestACreationThatFailsFreesItsPlace(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		fail, repair func(*testing.T, *limited)
		want         domain.ProblemCode
	}{
		"the catalog is out":           {func(t *testing.T, l *limited) { t.Helper(); l.matches.Stop(t) }, func(t *testing.T, l *limited) { t.Helper(); l.matches.Start(t) }, domain.DependencyUnavailableCode},
		"the events do not translate":  {func(t *testing.T, l *limited) { t.Helper(); l.matches.IngestUnknownEventType(t, match) }, func(t *testing.T, l *limited) { t.Helper(); l.matches.IngestEvents(t, match, 1) }, domain.MatchNotReplayableCode},
		"the store loses the answer":   {func(_ *testing.T, l *limited) { l.store.LoseAnswers() }, func(_ *testing.T, l *limited) { l.store.Start() }, domain.DependencyUnavailableCode},
		"the store does not answer":    {func(_ *testing.T, l *limited) { l.store.Stop() }, func(_ *testing.T, l *limited) { l.store.Start() }, domain.DependencyUnavailableCode},
		"the Match has no longer data": {func(t *testing.T, l *limited) { t.Helper(); l.matches.IngestEventsOutsideSchema(t, match) }, func(t *testing.T, l *limited) { t.Helper(); l.matches.IngestEvents(t, match, 1) }, domain.MatchNotReplayableCode},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			stage := newLimited(2).link(t)
			assertCreated(t, stage.create(t.Context()))

			tt.fail(t, stage)

			for range 3 {
				assertCode(t, stage.create(t.Context()), tt.want)
			}

			tt.repair(t, stage)
			assertCreated(t, stage.create(t.Context()))
			assertCode(t, stage.create(t.Context()), domain.TooManyReplaysCode)
		})
	}
}

type panickingSource struct{ domain.MatchSource }

func (panickingSource) LatestReading(context.Context, domain.MatchID) (domain.MatchReading, error) {
	panic("the source broke")
}

func TestACreationThatPanicsFreesItsPlace(t *testing.T) {
	t.Parallel()

	stage := newLimited(1).link(t)
	broken := domain.NewReplays(panickingSource{stage.matches}, stage.store, testsupport.NewFakeMatchEventStore(stage.clock), stage.clock,
		&testsupport.FakeReplayIDGenerator{}, stage.roster, domain.ReplayPlayer{})

	func() {
		defer func() { _ = recover() }()

		_, _ = broken.Create(t.Context(), match, domain.RealTime)
	}()

	assertCreated(t, stage.create(t.Context()))
}

func TestAReplayLeavesItsPlaceWhenItIsNoLongerActive(t *testing.T) {
	t.Parallel()

	const only domain.ReplayID = "00000000-0000-4000-8000-000000000001"

	for name, tt := range map[string]struct {
		leave func(*limited)
		want  domain.ProblemCode
	}{
		"it still plays":              {func(l *limited) { l.roster.Update(only, domain.ReplayPlaying) }, domain.TooManyReplaysCode},
		"it is paused":                {func(l *limited) { l.roster.Update(only, domain.ReplayPaused) }, domain.TooManyReplaysCode},
		"it completed":                {func(l *limited) { l.roster.Update(only, domain.ReplayCompleted) }, ""},
		"it ended":                    {func(l *limited) { l.roster.Update(only, domain.ReplayEnded) }, ""},
		"it has a second left":        {func(l *limited) { l.clock.Advance(24*time.Hour - time.Second) }, domain.TooManyReplaysCode},
		"it expired":                  {func(l *limited) { l.clock.Advance(24 * time.Hour) }, ""},
		"it expired and still played": {func(l *limited) { l.clock.Advance(24 * time.Hour); l.roster.Update(only, domain.ReplayPlaying) }, ""},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			stage := newLimited(1).link(t)
			assertCreated(t, stage.create(t.Context()))
			tt.leave(stage)
			assertCode(t, stage.create(t.Context()), tt.want)
		})
	}
}

func TestTheCountIsRedoneFromTheStore(t *testing.T) {
	t.Parallel()

	stage := newLimited(2).link(t)
	stage.keep(t, "a", domain.ReplayPlaying, time.Hour)
	stage.keep(t, "b", domain.ReplayPaused, time.Hour)
	stage.keep(t, "c", domain.ReplayPaused, 2*time.Hour)
	stage.keep(t, "d", domain.ReplayCompleted, time.Hour)
	stage.keep(t, "e", domain.ReplayPlaying, -time.Hour)
	stage.store.Stop()

	assertCode(t, stage.create(t.Context()), domain.DependencyUnavailableCode)

	if counts := stage.roster.CountByState(); counts != nil {
		t.Errorf("CountByState() = %v before the store answered, want none", counts)
	}

	stage.store.Start()
	assertCode(t, stage.create(t.Context()), domain.TooManyReplaysCode)

	if active := slices.Sorted(slices.Values(stage.roster.Active())); !slices.Equal(active, []domain.ReplayID{"a", "b", "c"}) {
		t.Errorf("Active() = %v, want every active one, also above the limit", active)
	}

	if got, want := stage.roster.CountByState(), (map[domain.ReplayState]int{
		domain.ReplayPlaying: 1, domain.ReplayPaused: 2, domain.ReplayCompleted: 1, domain.ReplayEnded: 0,
	}); !maps.Equal(got, want) {
		t.Errorf("CountByState() = %v, want %v", got, want)
	}

	stage.clock.Advance(time.Hour)
	assertCreated(t, stage.create(t.Context()))
	assertCode(t, stage.create(t.Context()), domain.TooManyReplaysCode)
}

type heldStandings struct {
	domain.ReplayStore

	release chan struct{}
}

func (s heldStandings) Standings(ctx context.Context) ([]domain.ReplayStanding, error) {
	standings, err := s.ReplayStore.Standings(ctx)
	<-s.release

	return standings, err
}

func TestARecallThatFinishesLateChangesNothing(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newLimited(1).link(t)
		stage.keep(t, "a", domain.ReplayPlaying, time.Hour)

		held := heldStandings{ReplayStore: stage.store, release: make(chan struct{})}
		stage.restart(1, held)

		recalled := make(chan error, 2)

		for range 2 {
			go func() { recalled <- stage.roster.Recall(t.Context()) }()
		}

		synctest.Wait()
		held.release <- struct{}{}

		if err := <-recalled; err != nil {
			t.Fatalf("Recall() = %v", err)
		}

		stage.roster.Update("a", domain.ReplayEnded)
		assertCreated(t, stage.create(t.Context()))

		held.release <- struct{}{}

		if err := <-recalled; err != nil {
			t.Fatalf("Recall() = %v", err)
		}

		if active := stage.roster.Active(); !slices.Equal(active, []domain.ReplayID{"00000000-0000-4000-8000-000000000001"}) {
			t.Errorf("Active() = %v, want only the Replay created after the first Recall", active)
		}
	})
}

func TestTheRosterForgetsNoReplayUnderSimultaneousUse(t *testing.T) {
	t.Parallel()

	stage := newLimited(20).link(t)
	stage.keep(t, "a", domain.ReplayPlaying, time.Hour)

	var using sync.WaitGroup

	for i := range 40 {
		using.Go(func() {
			if i%2 == 0 {
				_ = stage.roster.Recall(t.Context())
				stage.roster.Update("a", domain.ReplayPaused)

				return
			}

			_ = stage.create(t.Context())
		})
	}

	using.Wait()

	if active := len(stage.roster.Active()); active != 20 {
		t.Errorf("%d Replays are active, want 20", active)
	}
}
