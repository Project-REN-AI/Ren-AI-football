// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package consumer stores the MatchEvents it receives.
package consumer

import (
	"context"
	"errors"
	"log/slog"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// Outcome is how the consumer settled a MatchEvent.
type Outcome string

const (
	// Stored is the Outcome of an event the store did not have.
	Stored Outcome = "stored"
	// Repeated is the Outcome of an event the store already had.
	Repeated Outcome = "repeated"
	// Expired is the Outcome of an event dropped because its Replay expired.
	Expired Outcome = "expired"
)

// Consumer stores each MatchEvent of a subscription until its Replay expires,
// and only then settles it, as services/live/spec/IdempotentConsumer.tla
// describes. It tells who watches the Replay of every event stored, repeated or
// not, before it settles it. A store that is out holds the events until it is back. Shutdown
// stops it.
type Consumer struct {
	subscription domain.MatchEventSubscription
	replays      domain.ReplayStore
	events       domain.MatchEventStore
	clock        domain.Clock
	logger       *slog.Logger
	notify       func(ctx context.Context, published domain.Publication)
	observe      func(ctx context.Context, outcome Outcome)

	stop    context.CancelFunc
	stopped chan struct{}
}

// Start returns a Consumer that already receives. It hands each event the store has
// to notify, which must not block, and tells observe the Outcome of each one it
// settles.
func Start(subscription domain.MatchEventSubscription, replays domain.ReplayStore, events domain.MatchEventStore, clock domain.Clock,
	logger *slog.Logger, notify func(ctx context.Context, published domain.Publication), observe func(ctx context.Context, outcome Outcome),
) *Consumer {
	ctx, stop := context.WithCancel(context.Background())
	c := &Consumer{
		subscription: subscription, replays: replays, events: events, clock: clock, logger: logger, notify: notify, observe: observe,
		stop: stop, stopped: make(chan struct{}),
	}

	go func() {
		defer close(c.stopped)

		if err := c.subscription.Receive(ctx, c.settle); ctx.Err() == nil {
			c.logger.ErrorContext(ctx, "match events no longer received", slog.Any("error", err))
		}
	}()

	return c
}

// Shutdown stops receiving and waits for the event being stored until ctx is
// done. An event left unsettled comes again to the next run of the service.
func (c *Consumer) Shutdown(ctx context.Context) error {
	c.stop()

	select {
	case <-c.stopped:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (c *Consumer) settle(ctx context.Context, published domain.Publication) error {
	outcome, err := c.store(ctx, published.Event)
	if err != nil {
		return err
	}

	if outcome != Expired {
		c.notify(ctx, published)
	}

	c.observe(ctx, outcome)

	return nil
}

func (c *Consumer) store(ctx context.Context, event domain.MatchEvent) (Outcome, error) {
	var (
		replay         domain.Replay
		repeated, kept bool
	)

	err := c.untilAvailable(ctx, "read the replay of the event", func(ctx context.Context) (err error) {
		replay, err = c.replays.Get(ctx, event.Replay)

		return err
	})
	if isNotFound(err) {
		return Expired, nil
	}

	if err != nil {
		return "", err
	}

	if err := c.untilAvailable(ctx, "look the event up", func(ctx context.Context) (err error) {
		repeated, err = c.events.Contains(ctx, event.Replay, event.Index)

		return err
	}); err != nil {
		return "", err
	}

	if err := c.untilAvailable(ctx, "store the event", func(ctx context.Context) (err error) {
		kept, err = c.events.Store(ctx, event, replay.ExpiresAt)

		return err
	}); err != nil {
		return "", err
	}

	switch {
	case !kept:
		return Expired, nil
	case repeated:
		return Repeated, nil
	default:
		return Stored, nil
	}
}

func (c *Consumer) untilAvailable(ctx context.Context, action string, attempt func(ctx context.Context) error) error {
	return domain.UntilAvailable(ctx, c.clock, attempt, func(delay time.Duration, cause error) {
		c.logger.WarnContext(ctx, "dependency out, trying again", slog.String("action", action),
			slog.Duration("delay", delay), slog.Any("error", cause))
	})
}

func isNotFound(err error) bool {
	var refused *domain.DomainError

	return errors.As(err, &refused) && refused.Code() == domain.ReplayNotFoundCode
}
