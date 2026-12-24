// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"sync"
	"time"
)

// Audience tells which Replays have viewers. It is safe for concurrent use.
type Audience struct {
	clock       Clock
	mu          sync.Mutex
	attendances map[ReplayID]*attendance
}

type attendance struct {
	viewers    int
	watchers   int
	emptySince time.Time
	turned     context.Context
	turn       context.CancelFunc
}

// NewAudience returns an Audience without viewers, on clock.
func NewAudience(clock Clock) *Audience {
	return &Audience{clock: clock, attendances: map[ReplayID]*attendance{}}
}

// Join adds a viewer to the Replay with id until leave is called. Calling leave
// again does nothing.
func (a *Audience) Join(id ReplayID) (leave func()) {
	a.mu.Lock()
	defer a.mu.Unlock()

	joined := a.of(id)
	joined.viewers++

	if joined.viewers == 1 {
		joined.turnOver()
	}

	return sync.OnceFunc(func() {
		a.mu.Lock()
		defer a.mu.Unlock()

		joined.viewers--

		if joined.viewers == 0 {
			joined.emptySince = a.clock.Now()
			joined.turnOver()
		}

		a.dropIdle(id)
	})
}

// Watch returns the Attendance of the Replay with id, to Close when done. A Replay
// without viewers that nobody else watches counts as left now.
func (a *Audience) Watch(id ReplayID) *Attendance {
	a.mu.Lock()
	defer a.mu.Unlock()

	watched := a.of(id)
	watched.watchers++

	return &Attendance{audience: a, id: id, watched: watched}
}

func (a *Audience) of(id ReplayID) *attendance {
	found, exists := a.attendances[id]
	if !exists {
		found = &attendance{emptySince: a.clock.Now()}
		found.turnOver()
		a.attendances[id] = found
	}

	return found
}

func (a *Audience) dropIdle(id ReplayID) {
	if idle := a.attendances[id]; idle.viewers == 0 && idle.watchers == 0 {
		idle.turn()
		delete(a.attendances, id)
	}
}

func (a *attendance) turnOver() {
	if a.turn != nil {
		a.turn()
	}

	a.turned, a.turn = context.WithCancel(context.Background())
}

// Attendance tells whether the Replay it was got for has viewers.
type Attendance struct {
	audience *Audience
	id       ReplayID
	watched  *attendance
}

// Close stops watching the Replay. Call it once.
func (w *Attendance) Close() {
	w.audience.mu.Lock()
	defer w.audience.mu.Unlock()

	w.watched.watchers--
	w.audience.dropIdle(w.id)
}

// Present tells whether the Replay has a viewer now.
func (w *Attendance) Present() bool {
	w.audience.mu.Lock()
	defer w.audience.mu.Unlock()

	return w.watched.viewers > 0
}

// Await returns true once the Replay has a viewer, or false once it had none for
// patience since the last one left. It returns the error of ctx when ctx is done.
func (w *Attendance) Await(ctx context.Context, patience time.Duration) (bool, error) {
	for {
		present, deadline, turned := w.absence(patience)
		if err := ctx.Err(); err != nil {
			return false, err
		}

		if present || !w.audience.clock.Now().Before(deadline) {
			return present, nil
		}

		waiting, stop := UntilEither(ctx, turned)
		_ = w.audience.clock.WaitUntil(waiting, deadline)

		stop()
	}
}

// While returns a copy of ctx that is also done once the Replay has no viewer, and
// what releases it.
func (w *Attendance) While(ctx context.Context) (context.Context, context.CancelFunc) {
	w.audience.mu.Lock()
	present, turned := w.watched.viewers > 0, w.watched.turned
	w.audience.mu.Unlock()

	attended, stop := UntilEither(ctx, turned)
	if !present {
		stop()
	}

	return attended, stop
}

func (w *Attendance) absence(patience time.Duration) (present bool, deadline time.Time, turned context.Context) {
	w.audience.mu.Lock()
	defer w.audience.mu.Unlock()

	return w.watched.viewers > 0, w.watched.emptySince.Add(patience), w.watched.turned
}

// UntilEither returns a copy of ctx that is also done once other is, and what
// releases it.
func UntilEither(ctx, other context.Context) (context.Context, context.CancelFunc) {
	either, cancel := context.WithCancel(ctx)
	release := context.AfterFunc(other, cancel)

	if other.Err() != nil {
		cancel()
	}

	return either, func() {
		release()
		cancel()
	}
}
