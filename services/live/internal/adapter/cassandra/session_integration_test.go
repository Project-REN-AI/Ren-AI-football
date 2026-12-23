// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package cassandra_test

import (
	"testing"

	"github.com/moby/moby/client"
	"github.com/testcontainers/testcontainers-go"
	tccassandra "github.com/testcontainers/testcontainers-go/modules/cassandra"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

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

	session := newSession(t, host)

	testsupport.ReadinessCheckContract(t, testsupport.CheckedDependency{
		Check: session,
		Stop: func(t *testing.T) {
			t.Helper()

			if _, err := docker.ContainerPause(t.Context(), container.GetContainerID(), client.ContainerPauseOptions{}); err != nil {
				t.Fatalf("pause cassandra: %v", err)
			}
		},
		Start: func(t *testing.T) {
			t.Helper()

			if _, err := docker.ContainerUnpause(t.Context(), container.GetContainerID(), client.ContainerUnpauseOptions{}); err != nil {
				t.Fatalf("unpause cassandra: %v", err)
			}
		},
	})

	t.Run("fails once closed", func(t *testing.T) {
		session.Close()

		if err := session.Check(t.Context()); err == nil {
			t.Error("Check() = nil on a closed session, want an error")
		}
	})
}
