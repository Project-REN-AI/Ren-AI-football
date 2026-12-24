// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build architecture

package architecture_test

import (
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
)

var separatedPackages = []string{"producer", "consumer", "websocket", "reconciler"}

func TestDependencyRuleKeepsTheProducerTheConsumerTheWebSocketAndTheReconcilerApart(t *testing.T) {
	t.Parallel()

	for _, importer := range separatedPackages {
		for _, imported := range separatedPackages {
			if importer == imported {
				continue
			}

			t.Run(importer+" imports "+imported, func(t *testing.T) {
				t.Parallel()

				service := copyService(t)

				if output, err := checkDependencies(t, service); err != nil {
					t.Fatalf("go-arch-lint refuses the service as it is: %v\n%s", err, output)
				}

				write(t, filepath.Join(service, "internal", importer, "forbidden.go"),
					"package "+importer+"\n\nimport _ \""+modulePath+"/internal/"+imported+"\"\n")

				output, err := checkDependencies(t, service)
				if err == nil || !strings.Contains(output, importer) || !strings.Contains(output, "/internal/"+imported) {
					t.Errorf("go-arch-lint = %v, want it to refuse %s importing %s:\n%s", err, importer, imported, output)
				}
			})
		}
	}
}

func copyService(t *testing.T) string {
	t.Helper()

	service := t.TempDir()

	for _, name := range []string{".go-arch-lint.yml", "go.mod", "go.sum"} {
		content, err := os.ReadFile(filepath.Join(serviceRoot, name))
		if err != nil {
			t.Fatal(err)
		}

		write(t, filepath.Join(service, name), string(content))
	}

	for _, dir := range []string{"cmd", "internal"} {
		if err := os.CopyFS(filepath.Join(service, dir), os.DirFS(filepath.Join(serviceRoot, dir))); err != nil {
			t.Fatal(err)
		}
	}

	return service
}

func checkDependencies(t *testing.T, service string) (string, error) {
	t.Helper()

	output, err := exec.CommandContext(t.Context(), "go-arch-lint", "check", "--project-path", service, "--output-color=false").CombinedOutput()

	return string(output), err
}

func write(t *testing.T, path, content string) {
	t.Helper()

	if err := os.WriteFile(path, []byte(content), 0o600); err != nil {
		t.Fatal(err)
	}
}
