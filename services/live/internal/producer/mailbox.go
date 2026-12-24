// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package producer

import (
	"context"
	"sync"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type order struct {
	ctx     context.Context
	command domain.ReplayCommand
	answer  chan answer
}

type answer struct {
	replay domain.Replay
	err    error
}

type mailbox struct {
	mu      sync.Mutex
	pending []order
	arrived context.Context
	arrive  context.CancelFunc
}

func newMailbox() *mailbox {
	arrived, arrive := context.WithCancel(context.Background())

	return &mailbox{arrived: arrived, arrive: arrive}
}

func (m *mailbox) place(placed order) {
	m.mu.Lock()
	defer m.mu.Unlock()

	m.pending = append(m.pending, placed)
	m.arrive()
	m.arrived, m.arrive = context.WithCancel(context.Background())
}

func (m *mailbox) next() (order, bool) {
	m.mu.Lock()
	defer m.mu.Unlock()

	if len(m.pending) == 0 {
		return order{}, false
	}

	first := m.pending[0]
	m.pending = m.pending[1:]

	return first, true
}

func (m *mailbox) whileEmpty(ctx context.Context) (context.Context, context.CancelFunc) {
	m.mu.Lock()
	defer m.mu.Unlock()

	empty, release := domain.UntilEither(ctx, m.arrived)
	if len(m.pending) > 0 {
		release()
	}

	return empty, release
}

func (m *mailbox) untilNextArrival(ctx context.Context) (context.Context, context.CancelFunc) {
	m.mu.Lock()
	defer m.mu.Unlock()

	return domain.UntilEither(ctx, m.arrived)
}

func (m *mailbox) untilSoonAfterArrival(ctx context.Context) (context.Context, context.CancelFunc) {
	empty, release := m.whileEmpty(ctx)
	soon, cancel := context.WithCancel(ctx)

	stop := context.AfterFunc(empty, func() {
		grace, done := context.WithTimeout(soon, publishGrace)
		defer done()

		<-grace.Done()
		cancel()
	})

	return soon, func() {
		stop()
		release()
		cancel()
	}
}
