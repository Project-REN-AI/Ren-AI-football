// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package main_test

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/testcontainers/testcontainers-go"
	tccassandra "github.com/testcontainers/testcontainers-go/modules/cassandra"
	"github.com/testcontainers/testcontainers-go/network"
	"github.com/testcontainers/testcontainers-go/wait"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	binaryPath = "/live"
	httpPort   = "8080/tcp"

	cassandraAlias = "cassandra"
	statusDeadline = 30 * time.Second
)

func TestServiceIsReadyOnlyWhileCassandraAnswers(t *testing.T) {
	t.Parallel()

	cassandraNetwork, err := network.New(t.Context())
	testcontainers.CleanupNetwork(t, cassandraNetwork)

	if err != nil {
		t.Fatalf("create network: %v", err)
	}

	baseURL := startService(t, cassandraNetwork.Name)

	expect(t, baseURL+"/livez", http.StatusOK, "")
	expect(t, baseURL+"/readyz", http.StatusServiceUnavailable, `"code":"common.dependency-unavailable"`)
	expect(t, baseURL+"/matches", http.StatusNotFound, `"code":"common.not-found"`)

	cassandra, err := tccassandra.Run(t.Context(), testsupport.ComposeImage(t, "cassandra"),
		network.WithNetworkName([]string{cassandraAlias}, cassandraNetwork.Name))
	testcontainers.CleanupContainer(t, cassandra)

	if err != nil {
		t.Fatalf("start cassandra: %v", err)
	}

	expect(t, baseURL+"/readyz", http.StatusOK, "")

	if err := testcontainers.TerminateContainer(cassandra); err != nil {
		t.Fatalf("terminate cassandra: %v", err)
	}

	expect(t, baseURL+"/readyz", http.StatusServiceUnavailable, `"code":"common.dependency-unavailable"`)
	expect(t, baseURL+"/livez", http.StatusOK, "")
}

func TestServiceRefusesToStartWithoutCassandraHosts(t *testing.T) {
	t.Parallel()

	command := exec.CommandContext(t.Context(), buildLinuxBinary(t, false))
	command.Env = []string{}

	output, err := command.CombinedOutput()

	var exit *exec.ExitError
	if !errors.As(err, &exit) || exit.ExitCode() != 1 || !strings.Contains(string(output), "CASSANDRA_HOSTS") {
		t.Errorf("service = %v, want exit 1 naming CASSANDRA_HOSTS:\n%s", err, output)
	}
}

func expect(t *testing.T, url string, wantStatus int, wantBody string) {
	t.Helper()

	testsupport.Eventually(t, statusDeadline, func(context.Context) error {
		status, body := get(t, url)
		if status != wantStatus || !strings.Contains(body, wantBody) {
			return fmt.Errorf("GET %s = %d %s, want %d containing %q", url, status, body, wantStatus, wantBody)
		}

		return nil
	})
}

func startService(t *testing.T, networkName string) string {
	t.Helper()

	diffCoverageDir := os.Getenv(diffCoverageDirVariable)
	binary := buildLinuxBinary(t, diffCoverageDir != "")

	environment := map[string]string{"CASSANDRA_HOSTS": cassandraAlias}
	if diffCoverageDir != "" {
		environment["GOCOVERDIR"] = containerCoverDir
	}

	container, err := testcontainers.Run(t.Context(), testsupport.ComposeImage(t, "go-example-runtime"),
		testcontainers.WithFiles(testcontainers.ContainerFile{
			HostFilePath:      binary,
			ContainerFilePath: binaryPath,
			FileMode:          0o755,
		}),
		testcontainers.WithEntrypoint(binaryPath),
		testcontainers.WithEnv(environment),
		network.WithNetworkName(nil, networkName),
		testcontainers.WithExposedPorts(httpPort),
		testcontainers.WithWaitStrategy(wait.ForListeningPort(httpPort)))
	testcontainers.CleanupContainer(t, container)

	if err != nil {
		t.Fatalf("start container: %v", err)
	}

	if diffCoverageDir != "" {
		t.Cleanup(func() { writeContainerCoverage(t, container, diffCoverageDir) })
	}

	endpoint, err := container.PortEndpoint(t.Context(), httpPort, "http")
	if err != nil {
		t.Fatalf("resolve endpoint: %v", err)
	}

	return endpoint
}

func buildLinuxBinary(t *testing.T, withCoverage bool) string {
	t.Helper()

	binary := filepath.Join(t.TempDir(), "live")

	arguments := []string{"build", "-C", filepath.Join("..", ".."), "-o", binary}
	if withCoverage {
		arguments = append(arguments, "-cover", "-covermode=set", "-coverpkg=./...")
	}

	build := exec.CommandContext(t.Context(), "go", append(arguments, "./cmd/live")...)
	build.Env = append(os.Environ(), "CGO_ENABLED=0", "GOOS=linux")

	output, err := build.CombinedOutput()
	if err != nil {
		t.Fatalf("go build: %v\n%s", err, output)
	}

	return binary
}

func get(t *testing.T, url string) (int, string) {
	t.Helper()

	request, err := http.NewRequestWithContext(t.Context(), http.MethodGet, url, nil)
	if err != nil {
		t.Fatalf("new request: %v", err)
	}

	response, err := http.DefaultClient.Do(request)
	if err != nil {
		t.Fatalf("GET %s: %v", url, err)
	}

	defer func() { _ = response.Body.Close() }()

	body, err := io.ReadAll(response.Body)
	if err != nil {
		t.Fatalf("read body: %v", err)
	}

	return response.StatusCode, string(body)
}
