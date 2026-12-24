// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package main_test

import (
	"context"
	"errors"
	"fmt"
	"io"
	"maps"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"slices"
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

	managementPort = "8081/tcp"

	contractsDir   = "/contracts"
	publicHost     = "localhost:8085"
	cassandraAlias = "cassandra"
	kafkaAlias     = "kafka"
	statusDeadline = 30 * time.Second
)

var hostContractsDir = filepath.Join("..", "..", "..", "..", "contracts")

var settings = map[string]string{
	"CASSANDRA_HOSTS":             cassandraAlias,
	"KAFKA_BOOTSTRAP_SERVERS":     kafkaAlias + ":9092",
	"CATALOG_MANAGEMENT_BASE_URL": "http://catalog:8081",
	"INGESTION_API_BASE_URL":      "http://ingestion:8000",
	"CONTRACTS_DIR":               contractsDir,
	"WEB_ORIGIN":                  "http://localhost:3000",
	"LIVE_HOSTS":                  publicHost,
}

func TestServiceIsReadyOnlyWhileCassandraAnswers(t *testing.T) {
	t.Parallel()

	cassandraNetwork, err := network.New(t.Context())
	testcontainers.CleanupNetwork(t, cassandraNetwork)

	if err != nil {
		t.Fatalf("create network: %v", err)
	}

	service, baseURL := startService(t, cassandraNetwork.Name)
	expectLogged(t, service, "scoreboards not checked against the results", "CATALOG_API_BASE_URL")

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
	expect(t, baseURL+"/replays/7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9", http.StatusNotFound, `"code":"live.replay-not-found"`)

	if err := testcontainers.TerminateContainer(cassandra); err != nil {
		t.Fatalf("terminate cassandra: %v", err)
	}

	expect(t, baseURL+"/readyz", http.StatusServiceUnavailable, `"code":"common.dependency-unavailable"`)
	expect(t, baseURL+"/livez", http.StatusOK, "")
}

func TestServiceRefusesToStartWithoutItsSettings(t *testing.T) {
	t.Parallel()

	binary := buildLinuxBinary(t, false)

	for variable := range settings {
		t.Run(variable, func(t *testing.T) {
			t.Parallel()

			command := exec.CommandContext(t.Context(), binary)

			for other, value := range settings {
				if other != variable {
					command.Env = append(command.Env, other+"="+value)
				}
			}

			output, err := command.CombinedOutput()

			var exit *exec.ExitError
			if !errors.As(err, &exit) || exit.ExitCode() != 1 || !strings.Contains(string(output), variable+" is not set") {
				t.Errorf("service = %v, want exit 1 naming %s:\n%s", err, variable, output)
			}
		})
	}
}

func TestServiceRefusesToStartWithAnInvalidOptionalSetting(t *testing.T) {
	t.Parallel()

	binary := buildLinuxBinary(t, false)

	for name, tt := range map[string]struct {
		variable, want string
		values         []string
	}{
		"an abandonment that is no time": {"REPLAY_ABANDONED_AFTER", "must be a duration", []string{"10", "0s", "-1m", "soon"}},
		"a gap that is no time":          {"REPLAY_GAP_AFTER", "must be a duration", []string{"5", "0s", "-1s"}},
		"a check that is no time":        {"REPLAY_CHECK_AFTER", "must be a duration", []string{"90", "0s", "-1s"}},
		"a catalog that is no address":   {"CATALOG_API_BASE_URL", "is refused", []string{"catalog:8080", "ftp://catalog"}},
		"a limit that is no count":       {"REPLAY_MAX_ACTIVE", "must be a whole number from 1 up", []string{"0", "-1", "2.5", "many", "99999999999999999999"}},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			for _, value := range tt.values {
				command := exec.CommandContext(t.Context(), binary)
				command.Env = []string{tt.variable + "=" + value}

				for variable, setting := range settings {
					command.Env = append(command.Env, variable+"="+setting)
				}

				command.Env = append(command.Env, "CONTRACTS_DIR="+hostContractsDir)

				output, err := command.CombinedOutput()

				var exit *exec.ExitError
				if !errors.As(err, &exit) || exit.ExitCode() != 1 || !strings.Contains(string(output), tt.variable+" "+tt.want) {
					t.Errorf("service with %q = %v, want exit 1 naming the variable:\n%s", value, err, output)
				}
			}
		})
	}
}

func expect(t *testing.T, url string, wantStatus int, wantBody string) {
	t.Helper()

	testsupport.Eventually(t, statusDeadline, func(context.Context) error {
		status, body, err := get(t, url)
		if err != nil {
			return err
		}

		if status != wantStatus || !strings.Contains(body, wantBody) {
			return fmt.Errorf("GET %s = %d %s, want %d containing %q", url, status, body, wantStatus, wantBody)
		}

		return nil
	})
}

func startService(t *testing.T, networkName string) (*testcontainers.DockerContainer, string) {
	t.Helper()

	diffCoverageDir := os.Getenv(diffCoverageDirVariable)
	binary := buildLinuxBinary(t, diffCoverageDir != "")

	environment := maps.Clone(settings)
	if diffCoverageDir != "" {
		environment["GOCOVERDIR"] = containerCoverDir
	}

	container := runService(t, networkName, binary, environment)

	if diffCoverageDir != "" {
		t.Cleanup(func() { writeContainerCoverage(t, container, diffCoverageDir) })
	}

	endpoint, err := container.PortEndpoint(t.Context(), httpPort, "http")
	if err != nil {
		t.Fatalf("resolve endpoint: %v", err)
	}

	return container, endpoint
}

func expectLogged(t *testing.T, service *testcontainers.DockerContainer, fragments ...string) {
	t.Helper()

	testsupport.Eventually(t, statusDeadline, func(ctx context.Context) error {
		logs, err := service.Logs(ctx)
		if err != nil {
			return err
		}

		defer func() { _ = logs.Close() }()

		content, err := io.ReadAll(logs)
		if err != nil {
			return err
		}

		for line := range strings.Lines(string(content)) {
			if !slices.ContainsFunc(fragments, func(fragment string) bool { return !strings.Contains(line, fragment) }) {
				return nil
			}
		}

		return fmt.Errorf("no log line has %q:\n%s", fragments, content)
	})
}

func runService(t *testing.T, networkName, binary string, environment map[string]string) *testcontainers.DockerContainer {
	t.Helper()

	container, err := testcontainers.Run(t.Context(), testsupport.ComposeImage(t, "go-example-runtime"),
		testcontainers.WithFiles(
			testcontainers.ContainerFile{HostFilePath: binary, ContainerFilePath: binaryPath, FileMode: 0o755},
			testcontainers.ContainerFile{HostFilePath: hostContractsDir, ContainerFilePath: contractsDir, FileMode: 0o755}),
		testcontainers.WithEntrypoint(binaryPath),
		testcontainers.WithEnv(environment),
		network.WithNetworkName(nil, networkName),
		testcontainers.WithExposedPorts(httpPort, managementPort),
		testcontainers.WithWaitStrategy(wait.ForListeningPort(httpPort), wait.ForListeningPort(managementPort)))
	testcontainers.CleanupContainer(t, container)

	if err != nil {
		t.Fatalf("start container: %v", err)
	}

	return container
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

func get(t *testing.T, url string) (int, string, error) {
	t.Helper()

	request, err := http.NewRequestWithContext(t.Context(), http.MethodGet, url, nil)
	if err != nil {
		t.Fatalf("new request: %v", err)
	}

	request.Host = publicHost

	response, err := http.DefaultClient.Do(request)
	if err != nil {
		return 0, "", err
	}

	defer func() { _ = response.Body.Close() }()

	body, err := io.ReadAll(response.Body)

	return response.StatusCode, string(body), err
}
