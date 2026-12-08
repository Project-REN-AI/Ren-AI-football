// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package testsupport holds what the tests of the service share: the Fake of
// each port, the contract suite of each port, the helpers that read the
// root compose.yaml and the runner of the acceptance scenarios.
package testsupport

import (
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"testing"

	"go.yaml.in/yaml/v3"
)

type composeFile struct {
	Services map[string]struct {
		Image string `yaml:"image"`
	} `yaml:"services"`
}

// ComposeImageFrom returns the image of service in the Compose file at path,
// or an error if the file cannot be read or the service declares no image.
func ComposeImageFrom(path, service string) (string, error) {
	content, err := os.ReadFile(path)
	if err != nil {
		return "", fmt.Errorf("read compose file: %w", err)
	}

	var compose composeFile
	if err := yaml.Unmarshal(content, &compose); err != nil {
		return "", fmt.Errorf("parse %s: %w", path, err)
	}

	image := compose.Services[service].Image
	if image == "" {
		return "", fmt.Errorf("service %s has no image in %s", service, path)
	}

	return image, nil
}

// ComposeImage returns the image of service in the compose.yaml at the root
// of the repository, failing t if the service declares none.
func ComposeImage(t testing.TB, service string) string {
	t.Helper()

	image, err := ComposeImageFrom(rootComposeFile(), service)
	if err != nil {
		t.Fatal(err)
	}

	return image
}

func rootComposeFile() string {
	_, file, _, _ := runtime.Caller(0)

	return filepath.Join(filepath.Dir(file), "..", "..", "..", "..", "compose.yaml")
}
