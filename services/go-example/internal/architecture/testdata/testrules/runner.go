// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testrules

import "github.com/cucumber/godog"

func RunScenarios() int {
	return godog.TestSuite{}.Run()
}
