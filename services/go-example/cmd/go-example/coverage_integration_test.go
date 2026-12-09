// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package main_test

import (
	"archive/tar"
	"context"
	"errors"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/moby/moby/client"
	"github.com/testcontainers/testcontainers-go"
)

const (
	diffCoverageDirVariable = "REN_FOOTBALL_DIFF_COVERAGE_DIR"
	containerCoverDir       = "/tmp"
	binaryProfileName       = "go-example-container.out"
	mainSourceFile          = "/cmd/go-example/main.go"
	shutdownGrace           = 15 * time.Second
	collectTimeout          = time.Minute
)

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
		t.Errorf("service exited with code %d on SIGTERM, so it wrote no coverage counters", state.ExitCode)

		return
	}

	coverData := t.TempDir()
	if err := copyCoverData(ctx, container.GetContainerID(), coverData); err != nil {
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

		return
	}

	if err := requireCoveredMain(profile); err != nil {
		t.Error(err)
	}
}

func requireCoveredMain(profile string) error {
	content, err := os.ReadFile(profile)
	if err != nil {
		return err
	}

	for line := range strings.Lines(string(content)) {
		fields := strings.Fields(line)
		if len(fields) == 3 && strings.Contains(fields[0], mainSourceFile+":") && fields[2] != "0" {
			return nil
		}
	}

	return fmt.Errorf("%s covers no block of %s", profile, mainSourceFile)
}

func copyCoverData(ctx context.Context, containerID, destination string) error {
	docker, err := testcontainers.NewDockerClientWithOpts(ctx)
	if err != nil {
		return err
	}

	defer func() { _ = docker.Close() }()

	copied, err := docker.CopyFromContainer(ctx, containerID, client.CopyFromContainerOptions{SourcePath: containerCoverDir})
	if err != nil {
		return err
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
			return err
		}

		if header.Typeflag != tar.TypeReg {
			continue
		}

		name := filepath.Base(header.Name)
		if strings.HasPrefix(name, "covcounters.") {
			counters++
		}

		if err := writeFile(filepath.Join(destination, name), archive); err != nil {
			return err
		}
	}

	if counters == 0 {
		return errors.New("the service wrote no coverage counters on exit")
	}

	return nil
}

func writeFile(path string, content io.Reader) error {
	file, err := os.Create(path)
	if err != nil {
		return err
	}

	_, err = io.Copy(file, content)

	return errors.Join(err, file.Close())
}
