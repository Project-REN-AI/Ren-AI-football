// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport_test

import (
	"context"
	"errors"
	"slices"
	"testing"

	"github.com/cucumber/godog"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

func TestRunScenariosLeavesOutEveryPendingScenario(t *testing.T) {
	var ran []string

	testsupport.RunScenarios(t, []string{"testdata/pending.feature"}, func(scenario *godog.ScenarioContext) {
		scenario.Step(`^a step that passes$`, func() {})
		scenario.Step(`^a step that fails$`, func() error { return errors.New("a pending scenario ran") })
		scenario.After(func(ctx context.Context, sc *godog.Scenario, _ error) (context.Context, error) {
			ran = append(ran, sc.Name)

			return ctx, nil
		})
	})

	if want := []string{"a scenario that runs"}; !slices.Equal(ran, want) {
		t.Errorf("ran %q, want %q", ran, want)
	}
}
