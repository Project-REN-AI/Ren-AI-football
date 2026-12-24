// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"slices"
	"sync"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type fakeLog[T any] struct {
	FakeReadinessCheck

	mu      sync.Mutex
	entries []T
	changed chan struct{}
}

func newFakeLog[T any]() *fakeLog[T] {
	return &fakeLog[T]{changed: make(chan struct{})}
}

func (l *fakeLog[T]) send(ctx context.Context, entry T) error {
	if err := l.Check(ctx); err != nil {
		return domain.DependencyUnavailable(err)
	}

	l.mu.Lock()
	defer l.mu.Unlock()

	l.entries = append(l.entries, entry)
	l.wakeUp()

	return nil
}

func (l *fakeLog[T]) Start() {
	l.FakeReadinessCheck.Start()

	l.mu.Lock()
	defer l.mu.Unlock()

	l.wakeUp()
}

func (l *fakeLog[T]) wakeUp() {
	close(l.changed)
	l.changed = make(chan struct{})
}

func (l *fakeLog[T]) all() []T {
	l.mu.Lock()
	defer l.mu.Unlock()

	return slices.Clone(l.entries)
}

func (l *fakeLog[T]) await(ctx context.Context, position int) (T, error) {
	for {
		l.mu.Lock()
		entries, changed := l.entries, l.changed
		l.mu.Unlock()

		if err := ctx.Err(); err != nil {
			var none T

			return none, err
		}

		if position < len(entries) && l.Check(ctx) == nil {
			return entries[position], nil
		}

		select {
		case <-ctx.Done():
		case <-changed:
		}
	}
}
