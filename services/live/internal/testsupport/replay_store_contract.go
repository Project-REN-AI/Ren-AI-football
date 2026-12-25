// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"fmt"
	"reflect"
	"slices"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	storeTimeout  = 5 * time.Second
	shortLifetime = 2 * time.Second
)

// ReplayStoreOnClock is a domain.ReplayStore whose Replays expire by Clock, and
// how a test makes Clock reach an instant, and stops and starts what is behind
// the store.
type ReplayStoreOnClock struct {
	Store     domain.ReplayStore
	Clock     domain.Clock
	WaitUntil func(t *testing.T, instant time.Time)
	Stop      func(t *testing.T)
	Start     func(t *testing.T)
}

// ReplayStoreContract runs the behaviour every domain.ReplayStore keeps as
// subtests of t, one after the other, against the same store.
func ReplayStoreContract(t *testing.T, on ReplayStoreOnClock) {
	t.Helper()

	ids := &FakeReplayIDGenerator{}
	replayExpiringAfter := func(lifetime time.Duration, freezeFrames *domain.RawRecordVersion) domain.Replay {
		now := on.Clock.Now().Truncate(time.Millisecond)

		return domain.Replay{
			ID:          ids.NewReplayID(),
			Match:       "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d",
			State:       domain.ReplayPlaying,
			Speed:       30,
			TotalEvents: 4407,
			Reading: domain.MatchReading{
				Versions: domain.MatchVersions{
					Events:       domain.RawRecordVersion{RawRecord: "2f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", Version: 1<<63 - 1},
					FreezeFrames: freezeFrames,
				},
				References: domain.MatchReferences{HomeTeam: "779", AwayTeam: "771"},
			},
			CreatedAt: now,
			ExpiresAt: now.Add(lifetime),
		}
	}

	t.Run("gives back each Replay as it was created", func(t *testing.T) {
		with := replayExpiringAfter(time.Hour, &domain.RawRecordVersion{RawRecord: "3a9d2b5f-7c4e-5f80-8b2c-4d6e8f0a2b3c", Version: 3})
		with.Reading.References.Players = map[string]domain.PlayerID{
			"5503": "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d",
			"3009": "6f708192-a3b4-45c6-97d8-f90a1b2c3d4e",
		}
		without := replayExpiringAfter(24*time.Hour, nil)
		without.State, without.PauseRequested = domain.ReplayPaused, true
		with.HasFreezeFrames, without.HasFreezeFrames = new(true), new(false)
		unknown := replayExpiringAfter(time.Hour, with.Reading.Versions.FreezeFrames)

		for _, replay := range []domain.Replay{with, without, unknown} {
			if err := on.Store.Create(t.Context(), replay); err != nil {
				t.Fatalf("Create() = %v", WithCause(err))
			}
		}

		for _, want := range []domain.Replay{with, without, unknown} {
			if got, err := on.Store.Get(t.Context(), want.ID); err != nil || !reflect.DeepEqual(got, want) {
				t.Errorf("Get() = %+v, %v, want %+v", got, WithCause(err), want)
			}
		}
	})

	t.Run("has no Replay that was never created", func(t *testing.T) {
		_, err := on.Store.Get(t.Context(), ids.NewReplayID())
		expectCode(t, err, domain.ReplayNotFoundCode)
	})

	t.Run("loses a Replay when it expires and not before", func(t *testing.T) {
		short, long := replayExpiringAfter(shortLifetime, nil), replayExpiringAfter(time.Hour, nil)
		for _, replay := range []domain.Replay{short, long} {
			if err := on.Store.Create(t.Context(), replay); err != nil {
				t.Fatalf("Create() = %v", WithCause(err))
			}
		}

		if _, err := on.Store.Get(t.Context(), short.ID); err != nil {
			t.Errorf("Get() before it expires = %v", WithCause(err))
		}

		on.WaitUntil(t, short.ExpiresAt)
		Eventually(t, storeTimeout, func(ctx context.Context) error {
			if _, err := on.Store.Get(ctx, short.ID); codeOf(err) != domain.ReplayNotFoundCode {
				return fmt.Errorf("Get() past its end = %v, want %s", WithCause(err), domain.ReplayNotFoundCode)
			}

			return nil
		})

		if _, err := on.Store.Get(t.Context(), long.ID); err != nil {
			t.Errorf("Get() of the Replay that did not expire = %v", WithCause(err))
		}
	})

	t.Run("keeps no Replay that already expired", func(t *testing.T) {
		expired := replayExpiringAfter(0, nil)
		if err := on.Store.Create(t.Context(), expired); err != nil {
			t.Fatalf("Create() = %v", WithCause(err))
		}

		_, err := on.Store.Get(t.Context(), expired.ID)
		expectCode(t, err, domain.ReplayNotFoundCode)
	})

	t.Run("saves how far a Replay got and changes nothing else of it", func(t *testing.T) {
		for _, hasFreezeFrames := range []*bool{nil, new(true), new(false)} {
			want := replayExpiringAfter(time.Hour, nil)
			want.HasFreezeFrames = hasFreezeFrames
			if err := on.Store.Create(t.Context(), want); err != nil {
				t.Fatalf("Create() = %v", WithCause(err))
			}

			for _, progress := range []domain.Replay{
				{ID: want.ID, State: domain.ReplayPlaying, Position: 1, Speed: 30, ExpiresAt: want.ExpiresAt},
				{ID: want.ID, State: domain.ReplayPlaying, Position: 2, Speed: 2, ExpiresAt: want.ExpiresAt},
				{ID: want.ID, State: domain.ReplayPaused, Position: 2, Speed: 2, PauseRequested: true, ExpiresAt: want.ExpiresAt},
				{ID: want.ID, State: domain.ReplayPaused, Position: 2, Speed: 5, ExpiresAt: want.ExpiresAt},
				{ID: want.ID, State: domain.ReplayCompleted, Position: 4407, Speed: 5, ExpiresAt: want.ExpiresAt},
			} {
				if err := on.Store.SaveProgress(t.Context(), progress); err != nil {
					t.Fatalf("SaveProgress() = %v", WithCause(err))
				}

				want.State, want.Position, want.Speed, want.PauseRequested = progress.State, progress.Position, progress.Speed, progress.PauseRequested
				if got, err := on.Store.Get(t.Context(), want.ID); err != nil || !reflect.DeepEqual(got, want) {
					t.Errorf("Get() = %+v, %v, want %+v", got, WithCause(err), want)
				}
			}
		}
	})

	t.Run("tells the state of every Replay that did not expire", func(t *testing.T) {
		playing, paused, short := replayExpiringAfter(time.Hour, nil), replayExpiringAfter(time.Hour, nil), replayExpiringAfter(shortLifetime, nil)
		completed, ended := replayExpiringAfter(time.Hour, nil), replayExpiringAfter(time.Hour, nil)

		for _, replay := range []domain.Replay{playing, paused, short, completed, ended} {
			if err := on.Store.Create(t.Context(), replay); err != nil {
				t.Fatalf("Create() = %v", WithCause(err))
			}
		}

		paused.State, completed.State, ended.State, short.Position = domain.ReplayPaused, domain.ReplayCompleted, domain.ReplayEnded, 1
		for _, replay := range []domain.Replay{paused, completed, ended, short} {
			if err := on.Store.SaveProgress(t.Context(), replay); err != nil {
				t.Fatalf("SaveProgress() = %v", WithCause(err))
			}
		}

		on.WaitUntil(t, short.ExpiresAt)

		standings, err := on.Store.Standings(t.Context())
		if err != nil {
			t.Fatalf("Standings() = %v", WithCause(err))
		}

		for _, replay := range []domain.Replay{playing, paused, completed, ended} {
			if want := (domain.ReplayStanding{ID: replay.ID, State: replay.State, ExpiresAt: replay.ExpiresAt}); !slices.Contains(standings, want) {
				t.Errorf("Standings() = %v, want %v among them", standings, want)
			}
		}

		expectNoStanding(t, standings, short.ID)

		_, err = on.Store.Get(t.Context(), short.ID)
		expectCode(t, err, domain.ReplayNotFoundCode)
	})

	t.Run("does not bring to life a Replay it does not have", func(t *testing.T) {
		missing, expired := replayExpiringAfter(time.Hour, nil), replayExpiringAfter(0, nil)
		for _, replay := range []domain.Replay{missing, expired} {
			if err := on.Store.SaveProgress(t.Context(), replay); err != nil {
				t.Fatalf("SaveProgress() = %v", WithCause(err))
			}

			_, err := on.Store.Get(t.Context(), replay.ID)
			expectCode(t, err, domain.ReplayNotFoundCode)

			standings, err := on.Store.Standings(t.Context())
			if err != nil {
				t.Fatalf("Standings() = %v", WithCause(err))
			}

			expectNoStanding(t, standings, replay.ID)
		}
	})

	t.Run("discards a Replay, kept or not", func(t *testing.T) {
		kept := replayExpiringAfter(time.Hour, nil)
		if err := on.Store.Create(t.Context(), kept); err != nil {
			t.Fatalf("Create() = %v", WithCause(err))
		}

		for range 2 {
			if err := on.Store.Discard(t.Context(), kept.ID); err != nil {
				t.Fatalf("Discard() = %v", WithCause(err))
			}

			_, err := on.Store.Get(t.Context(), kept.ID)
			expectCode(t, err, domain.ReplayNotFoundCode)
		}
	})

	t.Run("discards a Replay whose creation failed", func(t *testing.T) {
		refused := replayExpiringAfter(time.Hour, nil)

		on.Stop(t)
		expectCode(t, on.Store.Create(t.Context(), refused), domain.DependencyUnavailableCode)
		expectCode(t, on.Store.Discard(t.Context(), refused.ID), domain.DependencyUnavailableCode)
		on.Start(t)

		if err := onceBack(t, func(ctx context.Context) error { return on.Store.Discard(ctx, refused.ID) }); err != nil {
			t.Fatalf("Discard() = %v", WithCause(err))
		}

		expectCode(t, onceBack(t, func(ctx context.Context) error {
			_, err := on.Store.Get(ctx, refused.ID)

			return err
		}), domain.ReplayNotFoundCode)

		var standings []domain.ReplayStanding

		if err := onceBack(t, func(ctx context.Context) (err error) {
			standings, err = on.Store.Standings(ctx)

			return err
		}); err != nil {
			t.Fatalf("Standings() = %v", WithCause(err))
		}

		expectNoStanding(t, standings, refused.ID)
	})

	t.Run("is unavailable while the store is out", func(t *testing.T) {
		kept := replayExpiringAfter(time.Hour, nil)
		if err := onceBack(t, func(ctx context.Context) error { return on.Store.Create(ctx, kept) }); err != nil {
			t.Fatalf("Create() = %v", WithCause(err))
		}

		on.Stop(t)

		expectCode(t, on.Store.Create(t.Context(), replayExpiringAfter(time.Hour, nil)), domain.DependencyUnavailableCode)

		expectCode(t, on.Store.SaveProgress(t.Context(), kept), domain.DependencyUnavailableCode)

		_, err := on.Store.Get(t.Context(), kept.ID)
		expectCode(t, err, domain.DependencyUnavailableCode)

		_, err = on.Store.Standings(t.Context())
		expectCode(t, err, domain.DependencyUnavailableCode)

		on.Start(t)

		if err := onceBack(t, func(ctx context.Context) error {
			_, err := on.Store.Get(ctx, kept.ID)

			return err
		}); err != nil {
			t.Errorf("Get() once the store is back = %v", WithCause(err))
		}
	})
}

func onceBack(t *testing.T, attempt func(ctx context.Context) error) error {
	t.Helper()

	var err error

	Eventually(t, recoveryDeadline, func(ctx context.Context) error {
		if err = attempt(ctx); codeOf(err) == domain.DependencyUnavailableCode {
			return WithCause(err)
		}

		return nil
	})

	return err
}

func expectNoStanding(t *testing.T, standings []domain.ReplayStanding, id domain.ReplayID) {
	t.Helper()

	if slices.ContainsFunc(standings, func(standing domain.ReplayStanding) bool { return standing.ID == id }) {
		t.Errorf("Standings() = %v, want no %s", standings, id)
	}
}

func expectCode(t *testing.T, err error, want domain.ProblemCode) {
	t.Helper()

	if got := codeOf(err); got != want {
		t.Errorf("error = %v with code %q, want code %q", WithCause(err), got, want)
	}
}

func codeOf(err error) domain.ProblemCode {
	var domainErr *domain.DomainError
	if errors.As(err, &domainErr) {
		return domainErr.Code()
	}

	return ""
}
