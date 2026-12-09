// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport_test

import (
	"os"
	"os/exec"
	"regexp"
	"strings"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

const seedVariable = "REN_FOOTBALL_TEST_SEED"

var (
	printedSeed = regexp.MustCompile(`REN_FOOTBALL_TEST_SEED=(\d+)`)
	firstDraw   = regexp.MustCompile(`first draw (\d+)`)
)

func TestSeedIsReadFromRenFootballTestSeed(t *testing.T) {
	t.Setenv(seedVariable, "424242")

	if got := testsupport.Seed(t); got != 424242 {
		t.Errorf("Seed() = %d, want 424242", got)
	}
}

func TestRandDrawsTheSameValuesOnlyFromTheSameSeed(t *testing.T) {
	t.Setenv(seedVariable, "424242")
	first := testsupport.Rand(t).Uint64()
	again := testsupport.Rand(t).Uint64()

	t.Setenv(seedVariable, "424243")
	other := testsupport.Rand(t).Uint64()

	if again != first {
		t.Errorf("two generators from seed 424242 drew %d and %d, want the same value", first, again)
	}
	if other == first {
		t.Errorf("seeds 424242 and 424243 both drew %d, want different values", first)
	}
}

func TestRandLogsItsFirstDraw(t *testing.T) {
	draw := testsupport.Rand(t).Uint64()
	if again := testsupport.Rand(t).Uint64(); again != draw {
		t.Fatalf("two generators from the run's seed drew %d and %d, want the same value", draw, again)
	}
	t.Logf("first draw %d", draw)
}

func TestSeedWithoutTheVariableIsDrawnPrintedAndReproduced(t *testing.T) {
	t.Parallel()

	drawn, err := runFirstDraw(t)
	if err != nil {
		t.Fatalf("run without %s: %v\n%s", seedVariable, err, drawn)
	}
	seed := submatch(t, printedSeed, drawn)

	reproduced, err := runFirstDraw(t, seedVariable+"="+seed)
	if err != nil {
		t.Fatalf("run with %s=%s: %v\n%s", seedVariable, seed, err, reproduced)
	}

	if got := submatch(t, printedSeed, reproduced); got != seed {
		t.Errorf("rerun printed %s=%s, want %s", seedVariable, got, seed)
	}
	if got, want := submatch(t, firstDraw, reproduced), submatch(t, firstDraw, drawn); got != want {
		t.Errorf("rerun with %s=%s drew %s, want %s", seedVariable, seed, got, want)
	}
}

func TestSeedFailsTheTestWhenTheVariableIsNotAnInteger(t *testing.T) {
	t.Parallel()

	output, err := runFirstDraw(t, seedVariable+"=kickoff")
	if err == nil {
		t.Fatalf("run with %s=kickoff passed, want a failure\n%s", seedVariable, output)
	}
	if want := `REN_FOOTBALL_TEST_SEED must be an integer, got "kickoff"`; !strings.Contains(output, want) {
		t.Errorf("output does not contain %q:\n%s", want, output)
	}
}

func runFirstDraw(t *testing.T, env ...string) (string, error) {
	t.Helper()

	run := exec.CommandContext(t.Context(), os.Args[0], "-test.run=^TestRandLogsItsFirstDraw$", "-test.v", "-test.count=1")
	for _, variable := range os.Environ() {
		if !strings.HasPrefix(variable, seedVariable+"=") {
			run.Env = append(run.Env, variable)
		}
	}
	run.Env = append(run.Env, env...)

	output, err := run.CombinedOutput()

	return string(output), err
}

func submatch(t *testing.T, pattern *regexp.Regexp, output string) string {
	t.Helper()

	match := pattern.FindStringSubmatch(output)
	if match == nil {
		t.Fatalf("output does not match %s:\n%s", pattern, output)
	}

	return match[1]
}
