// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"maps"
	"slices"
	"time"
)

// GapAfter is how long after its publication an event that is not stored counts as
// missing, unless the service is set up otherwise.
const GapAfter = 5 * time.Second

// Ledger knows which events of one Replay were published and which are stored.
// What it is told may come in any order, and more than once. Every index is from 1 up.
// It is not safe for concurrent use.
type Ledger struct {
	gapAfter time.Duration
	stored   indexSet
	waiting  map[int]time.Time
}

// NewLedger returns the Ledger of a Replay nothing is known of, for which an event
// is missing gapAfter after its publication.
func NewLedger(gapAfter time.Duration) *Ledger {
	return &Ledger{gapAfter: gapAfter, stored: indexSet{}, waiting: map[int]time.Time{}}
}

// Published tells that the event of index was published at an instant. Only the
// first time counts, and none for an event already stored.
func (l *Ledger) Published(index int, at time.Time) {
	if _, waits := l.waiting[index]; waits || l.stored.has(index) {
		return
	}

	l.waiting[index] = at
}

// Stored tells that the store has the event of index, and returns whether that is
// new.
func (l *Ledger) Stored(index int) bool {
	delete(l.waiting, index)

	return l.stored.add(index)
}

// Recall tells what a store had: a Replay at position, whose events up to there
// were published, at an instant if not known before, and the indexes stored.
func (l *Ledger) Recall(position int, stored []int, at time.Time) {
	for _, index := range stored {
		l.Stored(index)
	}

	for index := 1; index <= position; index++ {
		l.Published(index, at)
	}
}

func (l *Ledger) Missing(now time.Time) int {
	return len(l.MissingIndexes(now))
}

// MissingIndexes returns, in order, the indexes of the events missing at now.
func (l *Ledger) MissingIndexes(now time.Time) []int {
	missing := slices.Collect(maps.Keys(l.waiting))
	missing = slices.DeleteFunc(missing, func(index int) bool { return now.Before(l.missingAt(index)) })
	slices.Sort(missing)

	return missing
}

// NextMissingAt returns when, after now, one more event will be missing if it is not
// stored until then, and false if there is none.
func (l *Ledger) NextMissingAt(now time.Time) (time.Time, bool) {
	var next time.Time

	for index := range l.waiting {
		if at := l.missingAt(index); at.After(now) && (next.IsZero() || at.Before(next)) {
			next = at
		}
	}

	return next, !next.IsZero()
}

// Settled tells whether every event published is stored, even those too recent to be
// missing.
func (l *Ledger) Settled() bool {
	return len(l.waiting) == 0
}

func (l *Ledger) missingAt(index int) time.Time {
	return l.waiting[index].Add(l.gapAfter)
}
