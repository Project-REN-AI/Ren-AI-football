// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"fmt"
	"reflect"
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

		for _, replay := range []domain.Replay{with, without} {
			if err := on.Store.Create(t.Context(), replay); err != nil {
				t.Fatalf("Create() = %v", err)
			}
		}

		for _, want := range []domain.Replay{with, without} {
			if got, err := on.Store.Get(t.Context(), want.ID); err != nil || !reflect.DeepEqual(got, want) {
				t.Errorf("Get() = %+v, %v, want %+v", got, err, want)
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
				t.Fatalf("Create() = %v", err)
			}
		}

		if _, err := on.Store.Get(t.Context(), short.ID); err != nil {
			t.Errorf("Get() before it expires = %v", err)
		}

		on.WaitUntil(t, short.ExpiresAt)
		Eventually(t, storeTimeout, func(ctx context.Context) error {
			if _, err := on.Store.Get(ctx, short.ID); codeOf(err) != domain.ReplayNotFoundCode {
				return fmt.Errorf("Get() past its end = %v, want %s", err, domain.ReplayNotFoundCode)
			}

			return nil
		})

		if _, err := on.Store.Get(t.Context(), long.ID); err != nil {
			t.Errorf("Get() of the Replay that did not expire = %v", err)
		}
	})

	t.Run("keeps no Replay that already expired", func(t *testing.T) {
		expired := replayExpiringAfter(0, nil)
		if err := on.Store.Create(t.Context(), expired); err != nil {
			t.Fatalf("Create() = %v", err)
		}

		_, err := on.Store.Get(t.Context(), expired.ID)
		expectCode(t, err, domain.ReplayNotFoundCode)
	})

	t.Run("is unavailable while the store is out", func(t *testing.T) {
		kept := replayExpiringAfter(time.Hour, nil)
		if err := on.Store.Create(t.Context(), kept); err != nil {
			t.Fatalf("Create() = %v", err)
		}

		on.Stop(t)

		expectCode(t, on.Store.Create(t.Context(), replayExpiringAfter(time.Hour, nil)), domain.DependencyUnavailableCode)

		_, err := on.Store.Get(t.Context(), kept.ID)
		expectCode(t, err, domain.DependencyUnavailableCode)

		on.Start(t)
		Eventually(t, recoveryDeadline, func(ctx context.Context) error {
			_, err := on.Store.Get(ctx, kept.ID)

			return err
		})
	})
}

func expectCode(t *testing.T, err error, want domain.ProblemCode) {
	t.Helper()

	if got := codeOf(err); got != want {
		t.Errorf("error = %v with code %q, want code %q", err, got, want)
	}
}

func codeOf(err error) domain.ProblemCode {
	var domainErr *domain.DomainError
	if errors.As(err, &domainErr) {
		return domainErr.Code()
	}

	return ""
}
