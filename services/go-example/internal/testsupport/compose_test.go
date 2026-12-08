// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport_test

import (
	"os"
	"path/filepath"
	"regexp"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

const fixtureCompose = `services:
  base: &base
    profiles: [examples]
  postgres:
    image: postgres:18-alpine@sha256:0000000000000000000000000000000000000000000000000000000000000000
    profiles: [examples]
  merged:
    <<: *base
    image: alpine:3.24@sha256:1111111111111111111111111111111111111111111111111111111111111111
  go-example:
    build:
      context: .
  placeholder:
`

func writeCompose(t *testing.T) string {
	t.Helper()

	path := filepath.Join(t.TempDir(), "compose.yaml")
	if err := os.WriteFile(path, []byte(fixtureCompose), 0o600); err != nil {
		t.Fatal(err)
	}

	return path
}

func TestComposeImageFromReturnsTheImageOfTheService(t *testing.T) {
	t.Parallel()

	cases := map[string]string{
		"postgres": "postgres:18-alpine@sha256:0000000000000000000000000000000000000000000000000000000000000000",
		"merged":   "alpine:3.24@sha256:1111111111111111111111111111111111111111111111111111111111111111",
	}
	for service, want := range cases {
		t.Run(service, func(t *testing.T) {
			t.Parallel()

			got, err := testsupport.ComposeImageFrom(writeCompose(t), service)
			if err != nil {
				t.Fatalf("ComposeImageFrom(%q) returned error %v", service, err)
			}

			if got != want {
				t.Errorf("ComposeImageFrom(%q) = %q, want %q", service, got, want)
			}
		})
	}
}

func TestComposeImageFromFailsForAServiceWithoutImage(t *testing.T) {
	t.Parallel()

	for _, service := range []string{"go-example", "placeholder", "missing"} {
		t.Run(service, func(t *testing.T) {
			t.Parallel()

			image, err := testsupport.ComposeImageFrom(writeCompose(t), service)
			if err == nil {
				t.Errorf("ComposeImageFrom(%q) = %q, want an error", service, image)
			}
		})
	}
}

func TestComposeImageFromFailsForAMissingFile(t *testing.T) {
	t.Parallel()

	missing := filepath.Join(t.TempDir(), "compose.yaml")

	image, err := testsupport.ComposeImageFrom(missing, "postgres")
	if err == nil {
		t.Errorf("ComposeImageFrom(missing file) = %q, want an error", image)
	}
}

func TestComposeImageReadsThePinnedImagesOfTheRootComposeFile(t *testing.T) {
	t.Parallel()

	pinned := regexp.MustCompile(`^postgres:[^@]+@sha256:[0-9a-f]{64}$`)

	image := testsupport.ComposeImage(t, "postgres")
	if !pinned.MatchString(image) {
		t.Errorf("ComposeImage(postgres) = %q, want a postgres image pinned by digest", image)
	}
}
