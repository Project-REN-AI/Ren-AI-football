// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport_test

import (
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

func TestFakeClockHonoursTheClockContract(t *testing.T) {
	t.Parallel()

	testsupport.ClockContract(t, func(*testing.T) domain.Clock {
		return testsupport.NewFakeClock(time.Date(2026, time.December, 8, 9, 30, 0, 0, time.UTC))
	})
}

func TestFakeClockStandsStillUntilAdvanced(t *testing.T) {
	t.Parallel()

	clock := testsupport.NewFakeClock(time.Date(2026, time.December, 8, 9, 30, 0, 0, time.UTC))

	if got, want := clock.Now(), time.Date(2026, time.December, 8, 9, 30, 0, 0, time.UTC); !got.Equal(want) {
		t.Errorf("Now() = %v, want %v", got, want)
	}

	clock.Advance(90 * time.Second)

	if got, want := clock.Now(), time.Date(2026, time.December, 8, 9, 31, 30, 0, time.UTC); !got.Equal(want) {
		t.Errorf("Now() after Advance(90s) = %v, want %v", got, want)
	}
}

func TestFakeClockTellsTheStartInUTC(t *testing.T) {
	t.Parallel()

	saoPaulo := time.FixedZone("BRT", -3*60*60)
	clock := testsupport.NewFakeClock(time.Date(2026, time.December, 8, 6, 30, 0, 0, saoPaulo))

	got := clock.Now()
	if want := time.Date(2026, time.December, 8, 9, 30, 0, 0, time.UTC); got != want {
		t.Errorf("Now() = %v, want %v", got, want)
	}
}
