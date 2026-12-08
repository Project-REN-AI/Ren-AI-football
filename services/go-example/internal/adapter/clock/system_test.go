// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package clock_test

import (
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/clock"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

func TestSystemHonoursTheClockContract(t *testing.T) {
	t.Parallel()

	testsupport.ClockContract(t, func(*testing.T) domain.Clock { return clock.System{} })
}
