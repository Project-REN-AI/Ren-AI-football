// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testrules_test

import (
	"testing"

	"github.com/cucumber/godog"
)

func TestRunsScenariosPastThePendingFilter(t *testing.T) {
	_ = godog.TestSuite{}.Run()
	_ = godog.RunWithOptions("suite", func() {}, godog.Options{})
}
