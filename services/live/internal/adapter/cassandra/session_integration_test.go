// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package cassandra_test

import (
	"context"
	"errors"
	"reflect"
	"testing"
	"time"

	"github.com/moby/moby/client"
	"github.com/testcontainers/testcontainers-go"
	tccassandra "github.com/testcontainers/testcontainers-go/modules/cassandra"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/cassandra"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/clock"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

var errNotYet = errors.New("the instant has not come")

func TestSession(t *testing.T) {
	t.Parallel()

	container, err := tccassandra.Run(t.Context(), testsupport.ComposeImage(t, "cassandra"))
	testcontainers.CleanupContainer(t, container)

	if err != nil {
		t.Fatalf("start cassandra: %v", err)
	}

	host, err := container.ConnectionHost(t.Context())
	if err != nil {
		t.Fatalf("resolve host: %v", err)
	}

	docker, err := testcontainers.NewDockerClientWithOpts(t.Context())
	if err != nil {
		t.Fatalf("docker client: %v", err)
	}

	t.Cleanup(func() { _ = docker.Close() })

	stop := func(t *testing.T) {
		t.Helper()

		if _, err := docker.ContainerPause(t.Context(), container.GetContainerID(), client.ContainerPauseOptions{}); err != nil {
			t.Fatalf("pause cassandra: %v", err)
		}
	}
	start := func(t *testing.T) {
		t.Helper()

		if _, err := docker.ContainerUnpause(t.Context(), container.GetContainerID(), client.ContainerUnpauseOptions{}); err != nil {
			t.Fatalf("unpause cassandra: %v", err)
		}
	}

	session := newSession(t, host)

	t.Run("is a ReadinessCheck", func(t *testing.T) {
		testsupport.ReadinessCheckContract(t, testsupport.CheckedDependency{Check: session, Stop: stop, Start: start})
	})

	t.Run("holds a ReplayStore", func(t *testing.T) {
		testsupport.ReplayStoreContract(t, testsupport.ReplayStoreOnClock{
			Store: cassandra.NewReplayStore(session, clock.System{}),
			Clock: clock.System{},
			WaitUntil: func(t *testing.T, instant time.Time) {
				t.Helper()

				testsupport.Eventually(t, time.Until(instant)+time.Second, func(context.Context) error {
					if time.Now().Before(instant) {
						return errNotYet
					}

					return nil
				})
			},
			Stop:  stop,
			Start: start,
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
		if err := cassandra.NewReplayStore(session, clock.System{}).Create(t.Context(), kept); err != nil {
			t.Fatal(err)
		}

		got, err := cassandra.NewReplayStore(newSession(t, host), clock.System{}).Get(t.Context(), kept.ID)
		if err != nil || !reflect.DeepEqual(got, kept) {
			t.Errorf("Get() = %+v, %v, want %+v", got, err, kept)
		}
	})

	t.Run("applies again a migration that a crash left unrecorded, and loses nothing", func(t *testing.T) {
		store := cassandra.NewReplayStore(session, clock.System{})
		kept := domain.Replay{
			ID:        "8c2d3e4f-5061-4728-93a4-b5c6d7e8f90a",
			Match:     "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d",
			State:     domain.ReplayPlaying,
			Reading:   domain.MatchReading{Versions: domain.MatchVersions{Events: domain.RawRecordVersion{RawRecord: "2f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", Version: 1}}},
			ExpiresAt: time.Now().Add(time.Hour),
		}
		if err := store.Create(t.Context(), kept); err != nil {
			t.Fatal(err)
		}

		if code, output, err := container.Exec(t.Context(), []string{"cqlsh", "-e", "TRUNCATE live.schema_migrations"}); err != nil || code != 0 {
			t.Fatalf("forget the migrations: %d %v %v", code, output, err)
		}

		if _, err := cassandra.NewReplayStore(newSession(t, host), clock.System{}).Get(t.Context(), kept.ID); err != nil {
			t.Errorf("Get() = %v, want the Replay", err)
		}
	})

	t.Run("fails once closed", func(t *testing.T) {
		session.Close()

		if err := session.Check(t.Context()); err == nil {
			t.Error("Check() = nil on a closed session, want an error")
		}
	})
}
