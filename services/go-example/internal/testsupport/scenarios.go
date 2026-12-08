// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package testsupport holds what the tests of the service share, the
// acceptance runner included.
package testsupport

import (
	"testing"

	"github.com/cucumber/godog"
)

// RunScenarios runs, each as a subtest of t, the scenarios of the .feature
// files at paths with the steps that initialize registers, and fails t when
// one of them fails or has an undefined step. It leaves out every scenario
// tagged @pending, the pending scenarios whose ticket is not implemented yet.
//
// See ADR-0014
func RunScenarios(t *testing.T, paths []string, initialize func(*godog.ScenarioContext)) {
	t.Helper()

	suite := godog.TestSuite{
		ScenarioInitializer: initialize,
		Options: &godog.Options{
			Format:   "pretty",
			Paths:    paths,
			Strict:   true,
			Tags:     "~@pending",
			TestingT: t,
		},
	}
	if status := suite.Run(); status != 0 {
		t.Fatalf("godog exited with status %d", status)
	}
}
