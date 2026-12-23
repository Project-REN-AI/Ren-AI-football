// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package clock_test

import (
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/clock"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestSystem(t *testing.T) {
	t.Parallel()

	testsupport.ClockContract(t, clock.System{}, func(time.Duration) {})
}
