// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build architecture

package architecture_test

import (
	"encoding/json"
	"errors"
	"fmt"
	"os/exec"
	"path/filepath"
	"slices"
	"strings"
	"testing"
)

const testRulesFixture = "testdata/testrules"

type lintIssue struct {
	FromLinter string
	Text       string
	Pos        struct {
		Filename string
		Line     int
	}
}

func TestLinterRejectsMocksSleepTestcontainersOutsideIntegrationAndUnfilteredScenarios(t *testing.T) {
	issues := lintFixture(t, testRulesFixture)

	got := make([]string, 0, len(issues))
	for _, issue := range issues {
		got = append(got, fmt.Sprintf("%s:%d %s", filepath.Base(issue.Pos.Filename), issue.Pos.Line, issue.FromLinter))
	}
	slices.Sort(got)

	want := []string{
		"forbidden_test.go:10 depguard",
		"forbidden_test.go:11 depguard",
		"forbidden_test.go:12 depguard",
		"forbidden_test.go:16 forbidigo",
		"forbidden_test.go:9 depguard",
		"runner_test.go:12 forbidigo",
		"runner_test.go:13 forbidigo",
	}
	if !slices.Equal(got, want) {
		t.Errorf("lint issues = %q, want %q", got, want)
	}
}

func TestLinterMessagesSayWhatToUseInstead(t *testing.T) {
	issues := lintFixture(t, testRulesFixture)

	guidance := map[string]string{
		"github.com/golang/mock":                   "Fake",
		"go.uber.org/mock":                         "Fake",
		"github.com/stretchr/testify/mock":         "Fake",
		"github.com/testcontainers/testcontainers": "_integration_test.go",
		"time.Sleep":                               "polling with a deadline",
		"godog.TestSuite":                          "testsupport.RunScenarios",
		"godog.RunWithOptions":                     "testsupport.RunScenarios",
	}
	for subject, advice := range guidance {
		if !slices.ContainsFunc(issues, func(issue lintIssue) bool {
			return strings.Contains(issue.Text, subject) && strings.Contains(issue.Text, advice)
		}) {
			t.Errorf("no lint issue about %s advising %q; issues: %+v", subject, advice, issues)
		}
	}
}

// See ADR-0012
func lintFixture(t *testing.T, fixture string) []lintIssue {
	t.Helper()

	config, err := filepath.Abs(filepath.Join(serviceRoot, ".golangci.yml"))
	if err != nil {
		t.Fatal(err)
	}

	lint := exec.CommandContext(t.Context(), "golangci-lint", "run",
		"--config", config,
		"--output.json.path", "stdout",
		"--show-stats=false",
		"--issues-exit-code", "0",
		"./...")
	lint.Dir = fixture

	output, err := lint.Output()
	if err != nil {
		t.Fatalf("golangci-lint run in %s: %v\n%s", fixture, err, stderrOf(err))
	}

	var report struct{ Issues []lintIssue }
	if err := json.Unmarshal(output, &report); err != nil {
		t.Fatalf("decode golangci-lint report: %v\n%s", err, output)
	}

	return report.Issues
}

func stderrOf(err error) []byte {
	var exit *exec.ExitError
	if errors.As(err, &exit) {
		return exit.Stderr
	}

	return nil
}
