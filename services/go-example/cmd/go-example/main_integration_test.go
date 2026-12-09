// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package main_test

import (
	"archive/tar"
	"context"
	"errors"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/moby/moby/client"
	"github.com/testcontainers/testcontainers-go"
	"github.com/testcontainers/testcontainers-go/wait"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

const (
	binaryPath = "/go-example"
	httpPort   = "8080/tcp"

	diffCoverageDirVariable = "REN_FOOTBALL_DIFF_COVERAGE_DIR"
	containerCoverDir       = "/tmp"
	binaryProfileName       = "go-example-container.out"
	shutdownGrace           = 15 * time.Second
	collectTimeout          = time.Minute
)

func TestServiceGreetsOverHTTPInsideAContainer(t *testing.T) {
	t.Parallel()

	baseURL := startService(t)

	cases := []struct {
		name            string
		query           string
		wantStatus      int
		wantContentType string
		wantBody        string
	}{
		{name: "addresses the name", query: "name=Ren%20Football", wantStatus: http.StatusOK, wantContentType: "text/plain; charset=utf-8", wantBody: "Hello, Ren Football!"},
		{name: "rejects a missing name", query: "", wantStatus: http.StatusBadRequest, wantContentType: "application/problem+json", wantBody: `"parameter":"name"`},
		{name: "rejects a blank name", query: "name=%20", wantStatus: http.StatusUnprocessableEntity, wantContentType: "application/problem+json", wantBody: `"code":"example.blank-name"`},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			t.Parallel()

			status, contentType, body := get(t, baseURL+"/greetings?"+tc.query)
			if status != tc.wantStatus || contentType != tc.wantContentType || !strings.Contains(body, tc.wantBody) {
				t.Errorf("GET /greetings?%s = %d %q %q, want %d %q containing %q",
					tc.query, status, contentType, body, tc.wantStatus, tc.wantContentType, tc.wantBody)
			}
		})
	}
}

func startService(t *testing.T) string {
	t.Helper()

	diffCoverageDir := os.Getenv(diffCoverageDirVariable)
	binary := buildLinuxBinary(t, diffCoverageDir != "")

	options := []testcontainers.ContainerCustomizer{
		testcontainers.WithFiles(testcontainers.ContainerFile{
			HostFilePath:      binary,
			ContainerFilePath: binaryPath,
			FileMode:          0o755,
		}),
		testcontainers.WithEntrypoint(binaryPath),
		testcontainers.WithExposedPorts(httpPort),
		testcontainers.WithWaitStrategy(wait.ForListeningPort(httpPort)),
	}
	if diffCoverageDir != "" {
		options = append(options, testcontainers.WithEnv(map[string]string{"GOCOVERDIR": containerCoverDir}))
	}

	container, err := testcontainers.Run(t.Context(), testsupport.ComposeImage(t, "go-example-runtime"), options...)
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

	binary := filepath.Join(t.TempDir(), "go-example")

	arguments := []string{"build", "-C", filepath.Join("..", ".."), "-o", binary}
	if withCoverage {
		arguments = append(arguments, "-cover", "-covermode=set", "-coverpkg=./...")
	}

	build := exec.CommandContext(t.Context(), "go", append(arguments, "./cmd/go-example")...)
	build.Env = append(os.Environ(), "CGO_ENABLED=0", "GOOS=linux")

	output, err := build.CombinedOutput()
	if err != nil {
		t.Fatalf("go build: %v\n%s", err, output)
	}

	return binary
}

func writeContainerCoverage(t *testing.T, container *testcontainers.DockerContainer, diffCoverageDir string) {
	t.Helper()

	ctx, cancel := context.WithTimeout(context.WithoutCancel(t.Context()), collectTimeout)
	defer cancel()

	grace := shutdownGrace
	if err := container.Stop(ctx, &grace); err != nil {
		t.Errorf("stop container: %v", err)

		return
	}

	state, err := container.State(ctx)
	if err != nil {
		t.Errorf("read container state: %v", err)

		return
	}

	if state.ExitCode != 0 {
		t.Errorf("service exited with code %d on SIGTERM, want a graceful shutdown with code 0", state.ExitCode)

		return
	}

	coverData, err := copyCoverData(ctx, container.GetContainerID(), t.TempDir())
	if err != nil {
		t.Errorf("copy %s from container: %v", containerCoverDir, err)

		return
	}

	if err := os.MkdirAll(diffCoverageDir, 0o755); err != nil {
		t.Errorf("create %s: %v", diffCoverageDir, err)

		return
	}

	profile := filepath.Join(diffCoverageDir, binaryProfileName)

	convert := exec.CommandContext(ctx, "go", "tool", "covdata", "textfmt", "-i="+coverData, "-o="+profile)
	if output, err := convert.CombinedOutput(); err != nil {
		t.Errorf("go tool covdata textfmt: %v\n%s", err, output)
	}
}

func copyCoverData(ctx context.Context, containerID, destination string) (string, error) {
	docker, err := testcontainers.NewDockerClientWithOpts(ctx)
	if err != nil {
		return "", err
	}

	defer func() { _ = docker.Close() }()

	copied, err := docker.CopyFromContainer(ctx, containerID, client.CopyFromContainerOptions{SourcePath: containerCoverDir})
	if err != nil {
		return "", err
	}

	defer func() { _ = copied.Content.Close() }()

	counters := 0
	archive := tar.NewReader(copied.Content)

	for {
		header, err := archive.Next()
		if errors.Is(err, io.EOF) {
			break
		}

		if err != nil {
			return "", err
		}

		if header.Typeflag != tar.TypeReg {
			continue
		}

		name := filepath.Base(header.Name)
		if strings.HasPrefix(name, "covcounters.") {
			counters++
		}

		if err := writeFile(filepath.Join(destination, name), archive); err != nil {
			return "", err
		}
	}

	if counters == 0 {
		return "", errors.New("the service wrote no coverage counters on exit")
	}

	return destination, nil
}

func writeFile(path string, content io.Reader) error {
	file, err := os.Create(path)
	if err != nil {
		return err
	}

	_, err = io.Copy(file, content)

	return errors.Join(err, file.Close())
}

func get(t *testing.T, url string) (int, string, string) {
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

	return response.StatusCode, response.Header.Get("Content-Type"), string(body)
}
