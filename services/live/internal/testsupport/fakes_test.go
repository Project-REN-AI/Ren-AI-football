// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport_test

import (
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestFakeClock(t *testing.T) {
	t.Parallel()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.FixedZone("BRT", -3*60*60)))
	testsupport.ClockContract(t, clock)

	before := clock.Now()
	clock.Advance(time.Minute)

	if got := clock.Now().Sub(before); got != time.Minute {
		t.Errorf("the clock moved %v, want %v", got, time.Minute)
	}
}

func TestFakeReplayIDGenerator(t *testing.T) {
	t.Parallel()

	testsupport.ReplayIDGeneratorContract(t, &testsupport.FakeReplayIDGenerator{})
}

func TestFakeReplayStore(t *testing.T) {
	t.Parallel()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	store := testsupport.NewFakeReplayStore(clock)

	testsupport.ReplayStoreContract(t, testsupport.ReplayStoreOnClock{
		Store:     store,
		Clock:     clock,
		WaitUntil: func(_ *testing.T, instant time.Time) { clock.Advance(instant.Sub(clock.Now())) },
		Stop:      func(*testing.T) { store.Stop() },
		Start:     func(*testing.T) { store.Start() },
	})
}

func TestFakeMatchSource(t *testing.T) {
	t.Parallel()

	source := testsupport.NewFakeMatchSource()

	testsupport.MatchSourceContract(t, source, source)
}
