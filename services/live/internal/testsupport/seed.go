// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"math/rand/v2"
	"os"
	"strconv"
	"sync"
	"testing"
)

const (
	seedVariable = "REN_FOOTBALL_TEST_SEED"
	maxSeed      = 1<<31 - 1
)

var drawnSeed = sync.OnceValue(func() int64 { return rand.Int64N(maxSeed) + 1 })

// Seed returns the seed of this test run, read from REN_FOOTBALL_TEST_SEED. Without the variable it draws one,
// the same for every test of the test binary. Either way it logs REN_FOOTBALL_TEST_SEED=<seed> on tb, so a rerun
// with that variable draws the same values. It fails tb if the variable is not an integer.
func Seed(tb testing.TB) int64 {
	tb.Helper()

	seed := drawnSeed()
	if value := os.Getenv(seedVariable); value != "" {
		parsed, err := strconv.ParseInt(value, 10, 64)
		if err != nil {
			tb.Fatalf("%s must be an integer, got %q", seedVariable, value)
		}
		seed = parsed
	}
	tb.Logf("%s=%d", seedVariable, seed)

	return seed
}

// Rand returns a generator seeded with Seed(tb): every generator built from the same seed draws the same values.
func Rand(tb testing.TB) *rand.Rand {
	tb.Helper()

	seed := uint64(Seed(tb))

	return rand.New(rand.NewPCG(seed, seed))
}
