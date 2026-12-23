// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport_test

import (
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestFakeReadinessCheck(t *testing.T) {
	t.Parallel()

	readiness := testsupport.NewFakeReadinessCheck()

	testsupport.ReadinessCheckContract(t, testsupport.CheckedDependency{
		Check: readiness,
		Stop:  func(*testing.T) { readiness.Stop() },
		Start: func(*testing.T) { readiness.Start() },
	})
}
