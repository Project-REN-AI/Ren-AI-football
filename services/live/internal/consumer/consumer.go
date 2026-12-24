// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package consumer stores the MatchEvents it receives.
package consumer

import (
	"context"
	"errors"
	"log/slog"
	"sync"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const storeTimeout = 10 * time.Second

var errOutsideSchema = errors.New("the message is outside the schema of a match event")

// Outcome is how the consumer settled a MatchEvent it did not fail to store.
type Outcome string

const (
	// Stored is the Outcome of an event the store did not have.
	Stored Outcome = "stored"
	// Repeated is the Outcome of an event the store already had.
	Repeated Outcome = "repeated"
	// Expired is the Outcome of an event dropped because its Replay expired.
	Expired Outcome = "expired"
)

// Ports are the ports the Consumer runs on.
type Ports struct {
	Subscription domain.MatchEventSubscription
	Replays      domain.ReplayStore
	Events       domain.MatchEventStore
	Retries      domain.RetryQueue
	DeadLetters  domain.DeadLetterQueue
	Clock        domain.Clock
}

// Observer is told what became of each message once that is safe, from the
// goroutines of every stage at once.
type Observer struct {
	// Notified is told, before the message is settled, each event the store has,
	// repeated or not, and when it was first published. It must not block.
	Notified func(ctx context.Context, published domain.Publication)
	// Settled is told the Outcome of an event.
	Settled func(ctx context.Context, outcome Outcome)
	// Retried is told the stage a failed event waits at.
	Retried func(ctx context.Context, stage domain.DeliveryStage)
	// DeadLettered is told why a message went to the DeadLetterQueue.
	DeadLettered func(ctx context.Context, cause domain.FailureCause)
}

// Consumer tries once to store each MatchEvent it receives, until its Replay
// expires. An event it fails to store goes to the next DeliveryStage, or to the
// DeadLetterQueue after the last one, and so does at once a message that is no
// MatchEvent. Only then is the message settled, as
// services/live/spec/IdempotentConsumer.tla describes. Shutdown stops it.
type Consumer struct {
	ports    Ports
	logger   *slog.Logger
	observer Observer

	stop    context.CancelFunc
	stopped chan struct{}
}

// Start returns a Consumer that already receives, each DeliveryStage apart from
// the others.
func Start(ports Ports, logger *slog.Logger, observer Observer) *Consumer {
	ctx, stop := context.WithCancel(context.Background())
	c := &Consumer{ports: ports, logger: logger, observer: observer, stop: stop, stopped: make(chan struct{})}

	var receiving sync.WaitGroup
	for _, stage := range domain.DeliveryStages() {
		receiving.Go(func() { c.receive(ctx, stage) })
	}

	go func() {
		defer close(c.stopped)

		receiving.Wait()
	}()

	return c
}

// Shutdown stops receiving and waits for the messages being settled until ctx is
// done. A message left unsettled comes again to the next run of the service.
func (c *Consumer) Shutdown(ctx context.Context) error {
	c.stop()

	select {
	case <-c.stopped:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (c *Consumer) receive(ctx context.Context, stage domain.DeliveryStage) {
	err := c.ports.Subscription.Receive(ctx, stage, func(ctx context.Context, delivery domain.Delivery) error {
		return c.settle(ctx, stage, delivery)
	})
	if ctx.Err() == nil {
		c.logger.ErrorContext(ctx, "match events no longer received", slog.String("stage", stage.String()), slog.Any("error", err))
	}
}

func (c *Consumer) settle(ctx context.Context, stage domain.DeliveryStage, delivery domain.Delivery) error {
	if delivery.Event == nil {
		return c.sendToDeadLetters(ctx, stage, c.failed(stage, delivery, domain.CauseOutsideSchema), errOutsideSchema)
	}

	if err := c.waitForTheDelay(ctx, stage, delivery.FailedAt); err != nil {
		return err
	}

	outcome, err := c.store(ctx, *delivery.Event)
	if err == nil {
		if outcome != Expired {
			c.observer.Notified(ctx, domain.Publication{Event: *delivery.Event, At: delivery.Message.PublishedAt})
		}

		c.observer.Settled(ctx, outcome)

		return nil
	}

	if ctx.Err() != nil {
		return ctx.Err()
	}

	failed := c.failed(stage, delivery, domain.FailureCauseOf(err))
	if next, left := stage.Next(); left {
		return c.sendToNextRetry(ctx, stage, next, failed, err)
	}

	return c.sendToDeadLetters(ctx, stage, failed, err)
}

func (c *Consumer) waitForTheDelay(ctx context.Context, stage domain.DeliveryStage, failedAt time.Time) error {
	due, latest := failedAt.Add(stage.Delay()), c.ports.Clock.Now().Add(stage.Delay())
	if due.After(latest) {
		due = latest
	}

	return c.ports.Clock.WaitUntil(ctx, due)
}

func (c *Consumer) store(ctx context.Context, event domain.MatchEvent) (Outcome, error) {
	ctx, cancel := context.WithTimeout(ctx, storeTimeout)
	defer cancel()

	replay, err := c.ports.Replays.Get(ctx, event.Replay)
	if isNotFound(err) {
		return Expired, nil
	}

	if err != nil {
		return "", err
	}

	repeated, err := c.ports.Events.Contains(ctx, event.Replay, event.Index)
	if err != nil {
		return "", err
	}

	kept, err := c.ports.Events.Store(ctx, event, replay.ExpiresAt)

	switch {
	case err != nil:
		return "", err
	case !kept:
		return Expired, nil
	case repeated:
		return Repeated, nil
	default:
		return Stored, nil
	}
}

func (c *Consumer) failed(stage domain.DeliveryStage, delivery domain.Delivery, cause domain.FailureCause) domain.FailedMatchEvent {
	return domain.NewFailedMatchEvent(delivery.Message, stage, cause, c.ports.Clock.Now())
}

func (c *Consumer) sendToNextRetry(ctx context.Context, stage, next domain.DeliveryStage, failed domain.FailedMatchEvent, reason error) error {
	if err := c.untilAccepted(ctx, stage, func(ctx context.Context) error { return c.ports.Retries.Send(ctx, next, failed) }); err != nil {
		return err
	}

	c.logFailure(ctx, slog.LevelWarn, "match event not stored, trying it again later", stage, failed, reason)
	c.observer.Retried(ctx, next)

	return nil
}

func (c *Consumer) sendToDeadLetters(ctx context.Context, stage domain.DeliveryStage, failed domain.FailedMatchEvent, reason error) error {
	if err := c.untilAccepted(ctx, stage, func(ctx context.Context) error { return c.ports.DeadLetters.Send(ctx, failed) }); err != nil {
		return err
	}

	c.logFailure(ctx, slog.LevelError, "match event sent to the dead letters", stage, failed, reason)
	c.observer.DeadLettered(ctx, failed.Cause)

	return nil
}

func (c *Consumer) untilAccepted(ctx context.Context, stage domain.DeliveryStage, send func(ctx context.Context) error) error {
	return domain.UntilAvailable(ctx, c.ports.Clock, send, func(delay time.Duration, cause error) {
		c.logger.WarnContext(ctx, "failed match event not accepted, sending it again", slog.String("stage", stage.String()),
			slog.Duration("delay", delay), slog.Any("error", cause))
	})
}

func (c *Consumer) logFailure(ctx context.Context, level slog.Level, message string, stage domain.DeliveryStage, failed domain.FailedMatchEvent, reason error) {
	c.logger.LogAttrs(ctx, level, message, slog.String("stage", stage.String()), slog.String("cause", string(failed.Cause)),
		slog.Int("attempts", failed.Attempts), slog.Any("error", causeOf(reason)))
}

func causeOf(err error) error {
	if cause := errors.Unwrap(err); cause != nil {
		return cause
	}

	return err
}

func isNotFound(err error) bool {
	var refused *domain.DomainError

	return errors.As(err, &refused) && refused.Code() == domain.ReplayNotFoundCode
}
