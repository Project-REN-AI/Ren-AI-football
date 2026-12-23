// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build architecture

package architecture_test

import (
	"fmt"
	"path/filepath"
	"slices"
	"strings"
	"testing"
)

const determinismFixture = "testdata/determinism"

func TestLinterKeepsThePlatformClockAndRandomnessOutOfTheDomainAndSleepOutOfTestSupport(t *testing.T) {
	issues := lintFixture(t, determinismFixture)

	got := make([]string, 0, len(issues))
	for _, issue := range issues {
		got = append(got, fmt.Sprintf("%s:%d %s", filepath.Base(issue.Pos.Filename), issue.Pos.Line, issue.FromLinter))
	}
	slices.Sort(got)

	want := []string{
		"forbidden.go:13 forbidigo",
		"forbidden.go:14 forbidigo",
		"forbidden.go:15 forbidigo",
		"forbidden.go:16 forbidigo",
		"forbidden.go:17 forbidigo",
		"forbidden.go:18 forbidigo",
		"forbidden.go:19 forbidigo",
		"forbidden.go:20 forbidigo",
		"forbidden.go:24 forbidigo",
		"forbidden.go:6 depguard",
		"forbidden.go:7 depguard",
		"forbidden.go:8 depguard",
		"wait.go:8 forbidigo",
	}
	if !slices.Equal(got, want) {
		t.Errorf("lint issues = %q, want %q", got, want)
	}
}

func TestDomainDeterminismMessagesSayWhatToUseInstead(t *testing.T) {
	issues := lintFixture(t, determinismFixture)

	guidance := map[string]string{
		"time.Now":    "Clock port",
		"time.Since":  "Clock port",
		"time.Sleep":  "polling with a deadline",
		"math/rand":   "generator port",
		"crypto/rand": "generator port",
	}
	for subject, advice := range guidance {
		if !slices.ContainsFunc(issues, func(issue lintIssue) bool {
			return strings.Contains(issue.Text, subject) && strings.Contains(issue.Text, advice)
		}) {
			t.Errorf("no lint issue about %s advising %q; issues: %+v", subject, advice, issues)
		}
	}
}
