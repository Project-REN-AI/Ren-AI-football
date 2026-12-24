// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package producer

import (
	"context"
	"errors"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

var (
	errReplayGone    = errors.New("the replay expired or is not in the store")
	errMissingEvents = errors.New("the match has fewer events than the replay")
)

type performance struct {
	*Producer

	replay     domain.Replay
	attendance *domain.Attendance
	orders     *mailbox

	events        []domain.MatchEvent
	pace          *domain.Pace
	interruptedAt time.Time
}

func (p *performance) perform(ctx context.Context) error {
	for {
		if err := p.obey(ctx); err != nil || !p.replay.State.Active() {
			return err
		}

		if err := p.goOn(ctx); err != nil && !isInterruption(ctx, err) {
			return err
		}
	}
}

func isInterruption(ctx context.Context, err error) bool {
	return errors.Is(err, context.Canceled) && ctx.Err() == nil
}

func (p *performance) obey(ctx context.Context) error {
	for {
		if err := ctx.Err(); err != nil {
			return err
		}

		order, placed := p.orders.next()
		if !placed {
			return nil
		}

		if order.ctx.Err() != nil {
			continue
		}

		next, err := p.commanded(order.command)
		if err != nil {
			order.answer <- answer{err: err}

			continue
		}

		if err := p.keep(ctx, next.Attended(p.attendance.Present())); err != nil {
			return err
		}

		order.answer <- answer{replay: p.replay}
	}
}

func (p *performance) commanded(command domain.ReplayCommand) (domain.Replay, error) {
	if p.replay.Expired(p.clock.Now()) {
		return domain.Replay{}, domain.ReplayNotFound(p.replay.ID)
	}

	return p.replay.Obey(command)
}

func (p *performance) goOn(ctx context.Context) error {
	if err := p.keep(ctx, p.replay.Attended(p.attendance.Present())); err != nil {
		return err
	}

	undisturbed, release := p.orders.whileEmpty(ctx)
	defer release()

	present, err := p.attendance.Await(undisturbed, p.abandonedAfter)
	if err != nil {
		return err
	}

	if !present {
		return p.keep(ctx, p.replay.Ended())
	}

	if err := p.keep(ctx, p.replay.Attended(true)); err != nil {
		return err
	}

	watched, release := p.attendance.While(undisturbed)
	defer release()

	if p.replay.PauseRequested {
		return p.hold(ctx, watched)
	}

	return p.publishRest(ctx, watched)
}

func (p *performance) hold(ctx, watched context.Context) error {
	if err := p.clock.WaitUntil(watched, p.replay.ExpiresAt); err != nil {
		return err
	}

	return p.keep(ctx, p.replay.Ended())
}

func (p *performance) publishRest(ctx, watched context.Context) error {
	if err := p.rehearse(watched); err != nil {
		return err
	}

	defer func() { p.interruptedAt = p.clock.Now() }()

	for p.replay.State.Active() {
		if p.replay.Position >= len(p.events) {
			return errMissingEvents
		}

		next := p.replay.PublishedNext()

		if err := p.clock.WaitUntil(watched, p.pace.DueAt(next.Position)); err != nil {
			return err
		}

		event := p.events[p.replay.Position]
		if err := p.publish(ctx, watched, event); err != nil {
			return err
		}

		p.published(p.replay.ID, event.Index)

		if err := p.keep(ctx, next); err != nil {
			return err
		}

		p.pace.Reach(p.replay.Position, p.clock.Now())
	}

	return nil
}

func (p *performance) rehearse(watched context.Context) error {
	if p.pace != nil {
		now := p.clock.Now()
		p.pace.Postpone(now.Sub(p.interruptedAt))
		p.pace.Interrupt(p.replay.Position, p.replay.Speed, now)

		return nil
	}

	if err := p.persist(watched, "read the match events", func(ctx context.Context) (err error) {
		p.events, err = p.matches.MatchEvents(ctx, p.replay.ID, p.replay.Reading)

		return err
	}); err != nil {
		return err
	}

	p.pace = domain.NewPace(p.events, p.replay.Speed, p.replay.Position, p.clock.Now())

	return nil
}

func (p *performance) publish(ctx, watched context.Context, event domain.MatchEvent) error {
	return p.persist(watched, "publish the match event", func(context.Context) error {
		if p.replay.Expired(p.clock.Now()) {
			return errReplayGone
		}

		ctx, cancel := context.WithTimeout(ctx, publishTimeout)
		defer cancel()

		ctx, release := p.orders.untilSoonAfterArrival(ctx)
		defer release()

		return p.publisher.Publish(ctx, event)
	})
}

func (p *performance) keep(ctx context.Context, next domain.Replay) error {
	if next.State == p.replay.State && next.Position == p.replay.Position && next.Speed == p.replay.Speed &&
		next.PauseRequested == p.replay.PauseRequested {
		return nil
	}

	if err := p.persevere(ctx, p.orders, "save the progress of the replay", func(ctx context.Context) error {
		ctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), saveTimeout)
		defer cancel()

		return p.replays.SaveProgress(ctx, next)
	}); err != nil {
		return err
	}

	changed := next.State != p.replay.State
	p.replay = next
	p.roster.Update(next.ID, next.State)

	if changed {
		p.changed(next.ID, next.State)
	}

	return nil
}
