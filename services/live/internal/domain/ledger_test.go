// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"math"
	"slices"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const gapAfter = 5 * time.Second

var kickoff = time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC)

func TestAnEventIsMissingFiveSecondsAfterItsPublicationAndNotBefore(t *testing.T) {
	t.Parallel()

	ledger := domain.NewLedger(gapAfter)
	ledger.Published(1, kickoff)
	ledger.Published(2, kickoff.Add(time.Second))

	for _, tt := range []struct {
		after time.Duration
		want  []int
		next  time.Duration
	}{
		{0, nil, 5 * time.Second},
		{5*time.Second - time.Nanosecond, nil, 5 * time.Second},
		{5 * time.Second, []int{1}, 6 * time.Second},
		{6 * time.Second, []int{1, 2}, 0},
	} {
		now := kickoff.Add(tt.after)
		if got := ledger.MissingIndexes(now); !slices.Equal(got, tt.want) || ledger.Missing(now) != len(tt.want) {
			t.Errorf("after %v, missing %v (%d), want %v", tt.after, got, ledger.Missing(now), tt.want)
		}

		if next, any := ledger.NextMissingAt(now); any != (tt.next > 0) || any && !next.Equal(kickoff.Add(tt.next)) {
			t.Errorf("after %v, the next is missing at %v, %v, want %v after the first", tt.after, next, any, tt.next)
		}
	}
}

func TestAnEventStoredBeforeItCountsAsPublishedIsNeverMissing(t *testing.T) {
	t.Parallel()

	ledger := domain.NewLedger(gapAfter)

	if !ledger.Stored(1) || ledger.Stored(1) {
		t.Error("Stored() twice is not new once")
	}

	ledger.Published(1, kickoff)

	if missing := ledger.Missing(kickoff.Add(time.Hour)); missing != 0 || !ledger.Settled() {
		t.Errorf("%d events are missing, settled %v, want none", missing, ledger.Settled())
	}
}

func TestAPublicationAgainKeepsTheTimeOfTheFirst(t *testing.T) {
	t.Parallel()

	ledger := domain.NewLedger(gapAfter)
	ledger.Published(1, kickoff)
	ledger.Published(1, kickoff.Add(4*time.Second))
	ledger.Recall(2, nil, kickoff.Add(4*time.Second))

	if missing := ledger.MissingIndexes(kickoff.Add(gapAfter)); !slices.Equal(missing, []int{1}) {
		t.Errorf("missing %v, want the first event alone", missing)
	}
}

func TestAPublicationCountsNoneOfTheEventsBeforeIt(t *testing.T) {
	t.Parallel()

	ledger := domain.NewLedger(gapAfter)
	ledger.Published(4, kickoff)

	if missing := ledger.MissingIndexes(kickoff.Add(gapAfter)); !slices.Equal(missing, []int{4}) {
		t.Errorf("missing %v, want only the event known to be published", missing)
	}
}

func TestAnyInterleavingEndsWithTheEventsPublishedAndNotStored(t *testing.T) {
	t.Parallel()

	const (
		rounds  = 300
		largest = 200
	)

	random := testsupport.Rand(t)

	for range rounds {
		ledger := domain.NewLedger(gapAfter)
		published, stored := map[int]bool{}, map[int]bool{math.MaxInt32: true}
		ledger.Stored(math.MaxInt32)

		for range random.IntN(200) {
			at, index := kickoff.Add(time.Duration(random.IntN(10_000))*time.Millisecond), 1+random.IntN(largest)

			switch random.IntN(5) {
			case 0, 1:
				ledger.Published(index, at)
				published[index] = true
			case 2, 3:
				if isNew := ledger.Stored(index); isNew == stored[index] {
					t.Fatalf("Stored(%d) = %v, want %v", index, isNew, !stored[index])
				}

				stored[index] = true
			default:
				position := random.IntN(largest / 10)
				ledger.Recall(position, []int{index}, at)
				stored[index] = true

				for before := 1; before <= position; before++ {
					published[before] = true
				}
			}
		}

		var want []int

		for index := range largest + 1 {
			if published[index] && !stored[index] {
				want = append(want, index)
			}
		}

		if got := ledger.MissingIndexes(kickoff.Add(time.Minute)); !slices.Equal(got, want) || ledger.Settled() != (len(want) == 0) {
			t.Fatalf("missing %v, settled %v, want %v", got, ledger.Settled(), want)
		}
	}
}
