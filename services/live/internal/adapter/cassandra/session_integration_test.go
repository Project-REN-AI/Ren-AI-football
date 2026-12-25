// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package cassandra_test

import (
	"context"
	"errors"
	"reflect"
	"runtime"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/moby/moby/client"
	"github.com/testcontainers/testcontainers-go"
	tccassandra "github.com/testcontainers/testcontainers-go/modules/cassandra"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/cassandra"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/clock"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/identity"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	migrationDeadline    = 30 * time.Second
	reconnectionDeadline = 30 * time.Second
	closeDeadline        = 4 * time.Second
)

var errNotYet = errors.New("the instant has not come")

func TestSession(t *testing.T) {
	t.Parallel()

	container, err := tccassandra.Run(t.Context(), testsupport.ComposeImage(t, "cassandra"))
	testcontainers.CleanupContainer(t, container)

	if err != nil {
		t.Fatalf("start cassandra: %v", testsupport.WithCause(err))
	}

	host, err := container.ConnectionHost(t.Context())
	if err != nil {
		t.Fatalf("resolve host: %v", testsupport.WithCause(err))
	}

	docker, err := testcontainers.NewDockerClientWithOpts(t.Context())
	if err != nil {
		t.Fatalf("docker client: %v", testsupport.WithCause(err))
	}

	t.Cleanup(func() { _ = docker.Close() })

	stop := func(t *testing.T) {
		t.Helper()

		if _, err := docker.ContainerPause(t.Context(), container.GetContainerID(), client.ContainerPauseOptions{}); err != nil {
			t.Fatalf("pause cassandra: %v", testsupport.WithCause(err))
		}
	}
	start := func(t *testing.T) {
		t.Helper()

		if _, err := docker.ContainerUnpause(t.Context(), container.GetContainerID(), client.ContainerUnpauseOptions{}); err != nil {
			t.Fatalf("unpause cassandra: %v", testsupport.WithCause(err))
		}
	}

	t.Run("is a ReadinessCheck", func(t *testing.T) {
		testsupport.ReadinessCheckContract(t, testsupport.CheckedDependency{Check: readySession(t, host), Stop: stop, Start: start})
	})

	t.Run("holds a ReplayStore", func(t *testing.T) {
		testsupport.ReplayStoreContract(t, testsupport.ReplayStoreOnClock{
			Store:     cassandra.NewReplayStore(readySession(t, host), clock.System{}),
			Clock:     clock.System{},
			WaitUntil: waitUntil,
			Stop:      stop,
			Start:     start,
		})
	})

	t.Run("holds a MatchEventStore", func(t *testing.T) {
		testsupport.MatchEventStoreContract(t, identity.Random{}, testsupport.MatchEventStoreOnClock{
			Store:     cassandra.NewMatchEventStore(readySession(t, host), clock.System{}),
			Clock:     clock.System{},
			WaitUntil: waitUntil,
			Stop:      stop,
			Start:     start,
		})
	})

	t.Run("keeps the Replays when another session opens and finds the migrations applied", func(t *testing.T) {
		now := time.Now().UTC().Truncate(time.Millisecond)
		kept := domain.Replay{
			ID:        "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9",
			Match:     "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d",
			State:     domain.ReplayPlaying,
			Reading:   domain.MatchReading{Versions: domain.MatchVersions{Events: domain.RawRecordVersion{RawRecord: "2f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", Version: 1}}},
			CreatedAt: now,
			ExpiresAt: now.Add(time.Hour),
		}
		if err := cassandra.NewReplayStore(readySession(t, host), clock.System{}).Create(t.Context(), kept); err != nil {
			t.Fatal(testsupport.WithCause(err))
		}

		got, err := cassandra.NewReplayStore(readySession(t, host), clock.System{}).Get(t.Context(), kept.ID)
		if err != nil || !reflect.DeepEqual(got, kept) {
			t.Errorf("Get() = %+v, %v, want %+v", got, testsupport.WithCause(err), kept)
		}
	})

	t.Run("applies again a migration that a crash left unrecorded, and loses nothing", func(t *testing.T) {
		store := cassandra.NewReplayStore(readySession(t, host), clock.System{})
		kept := domain.Replay{
			ID:        "8c2d3e4f-5061-4728-93a4-b5c6d7e8f90a",
			Match:     "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d",
			State:     domain.ReplayPlaying,
			Reading:   domain.MatchReading{Versions: domain.MatchVersions{Events: domain.RawRecordVersion{RawRecord: "2f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", Version: 1}}},
			ExpiresAt: time.Now().Add(time.Hour),
		}
		if err := store.Create(t.Context(), kept); err != nil {
			t.Fatal(testsupport.WithCause(err))
		}

		if code, output, err := container.Exec(t.Context(), []string{"cqlsh", "-e", "TRUNCATE live.schema_migrations"}); err != nil || code != 0 {
			t.Fatalf("forget the migrations: %d %v %v", code, output, testsupport.WithCause(err))
		}

		if _, err := cassandra.NewReplayStore(readySession(t, host), clock.System{}).Get(t.Context(), kept.ID); err != nil {
			t.Errorf("Get() = %v, want the Replay", testsupport.WithCause(err))
		}
	})

	t.Run("reads a Replay kept before Replays had a speed, a requested pause and whether they have freeze frames", func(t *testing.T) {
		const old domain.ReplayID = "9d3e4f50-6172-4839-84b5-c6d7e8f90a1b"

		expiresAt := time.Now().UTC().Truncate(time.Millisecond).Add(time.Hour)
		insert := `INSERT INTO live.replays (id, match, state, total_events, events_raw_record, events_version,
			freeze_frames_raw_record, freeze_frames_version, created_at, expires_at)
			VALUES (` + string(old) + `, 9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d, 'PAUSED', 3, 2f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b, 1,
			3a9d2b5f-7c4e-5f80-8b2c-4d6e8f0a2b3c, 1, toTimestamp(now()), '` + expiresAt.Format("2006-01-02T15:04:05.000Z0700") + `')`
		if code, output, err := container.Exec(t.Context(), []string{"cqlsh", "-e", insert}); err != nil || code != 0 {
			t.Fatalf("insert the old Replay: %d %v %v", code, output, testsupport.WithCause(err))
		}

		store := cassandra.NewReplayStore(readySession(t, host), clock.System{})

		got, err := store.Get(t.Context(), old)
		if err != nil || got.Speed != domain.RealTime || got.Position != 0 || got.PauseRequested {
			t.Errorf("Get() = %+v, %v, want it at the position 0 and the speed %d, paused by absence", got, testsupport.WithCause(err), domain.RealTime)
		}

		if got.Reading.Versions.FreezeFrames == nil || got.HasFreezeFrames != nil {
			t.Errorf("Get() = %+v, want freeze frames and nothing told of whether an event has one", got)
		}

		if err := store.SaveProgress(t.Context(), got); err != nil {
			t.Fatalf("SaveProgress() = %v", testsupport.WithCause(err))
		}

		if saved, err := store.Get(t.Context(), old); err != nil || !reflect.DeepEqual(saved, got) {
			t.Errorf("Get() once its progress was saved = %+v, %v, want %+v", saved, testsupport.WithCause(err), got)
		}

		standings, err := store.Standings(t.Context())
		want := domain.ReplayStanding{ID: old, State: domain.ReplayPaused, ExpiresAt: expiresAt}

		if err != nil || !slices.Contains(standings, want) {
			t.Errorf("Standings() = %v, %v, want %v among them", standings, testsupport.WithCause(err), want)
		}
	})

	t.Run("closes in time while it reconnects to a cluster that came back, and fails from then on", func(t *testing.T) {
		session := readySession(t, host)

		stop(t)
		awaitCall(t, "controlConn).attemptReconnect(")
		start(t)

		begun := time.Now()
		session.Close()

		if took := time.Since(begun); took > closeDeadline {
			t.Errorf("Close() took %v, want at most %v", took, closeDeadline)
		}

		if err := session.Check(t.Context()); err == nil {
			t.Error("Check() = nil on a closed session, want an error")
		}
	})
}

func readySession(t *testing.T, host string) *cassandra.Session {
	t.Helper()

	session := newSession(t, host)
	testsupport.Eventually(t, migrationDeadline, session.Check)

	return session
}

func waitUntil(t *testing.T, instant time.Time) {
	t.Helper()

	testsupport.Eventually(t, time.Until(instant)+time.Second, func(context.Context) error {
		if time.Now().Before(instant) {
			return errNotYet
		}

		return nil
	})
}

func awaitCall(t *testing.T, call string) {
	t.Helper()

	testsupport.Eventually(t, reconnectionDeadline, func(context.Context) error {
		stacks := make([]byte, 1<<22)
		stacks = stacks[:runtime.Stack(stacks, true)]

		if strings.Contains(string(stacks), call) {
			return nil
		}

		return errNotYet
	})
}
