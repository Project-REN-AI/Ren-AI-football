// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package producer publishes the MatchEvents of the Replays at their rhythm.
package producer

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"sync"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	saveTimeout    = 5 * time.Second
	publishTimeout = time.Minute

	stoppedMessage = "replay stopped"
)

// Producer publishes the events of the active Replays, each one at its Pace and
// only while its Audience has a viewer: it pauses a Replay that nobody watches, and
// ends one that nobody watched for too long or that cannot go on. It is the only
// one that changes the state of a Replay. It keeps the position of a Replay after each event the
// publisher confirms and before the next one, so that a Replay whose service
// crashed goes on from there, maybe repeating one event. A dependency that is out
// holds the Replays until it is back. Shutdown stops it.
type Producer struct {
	matches   domain.MatchSource
	replays   domain.ReplayStore
	publisher domain.MatchEventPublisher
	audience  *domain.Audience
	clock     domain.Clock
	logger    *slog.Logger

	abandonedAfter time.Duration
	changed        func(domain.ReplayID, domain.ReplayState)

	stop    context.CancelFunc
	stopped context.Context
	mu      sync.Mutex
	playing map[domain.ReplayID]playback
	refused map[domain.ReplayID]struct{}
	running sync.WaitGroup
}

type playback struct {
	stop    context.CancelFunc
	stopped chan struct{}
}

// New returns a Producer that plays nothing until Resume or Start. It ends a Replay
// that nobody watched for abandonedAfter, and tells changed, which must not block,
// each new state of a Replay once the store keeps it.
func New(matches domain.MatchSource, replays domain.ReplayStore, publisher domain.MatchEventPublisher, audience *domain.Audience, clock domain.Clock,
	logger *slog.Logger, abandonedAfter time.Duration, changed func(domain.ReplayID, domain.ReplayState),
) *Producer {
	stopped, stop := context.WithCancel(context.Background())

	return &Producer{
		matches: matches, replays: replays, publisher: publisher, audience: audience, clock: clock, logger: logger,
		abandonedAfter: abandonedAfter, changed: changed,
		stop: stop, stopped: stopped,
		playing: map[domain.ReplayID]playback{}, refused: map[domain.ReplayID]struct{}{},
	}
}

// Resume starts, without waiting for the store to answer, every active Replay
// that a former run of the service left.
func (p *Producer) Resume() {
	p.mu.Lock()
	defer p.mu.Unlock()

	p.run(func(ctx context.Context) {
		var active []domain.ReplayID

		err := p.persist(ctx, "list the active replays", func(ctx context.Context) (err error) {
			active, err = p.replays.Active(ctx)

			return err
		})
		if err != nil {
			p.logStop(ctx, "active replays not resumed", err)

			return
		}

		for _, id := range active {
			p.Start(id)
		}
	})
}

// Start plays, from the position the store has and once it has a viewer, the Replay
// with id. It returns at once and does nothing for a Replay that is already playing
// or that Discard refused.
func (p *Producer) Start(id domain.ReplayID) {
	p.mu.Lock()
	defer p.mu.Unlock()

	_, playing := p.playing[id]
	if _, refused := p.refused[id]; playing || refused {
		return
	}

	playable, stop := context.WithCancel(p.stopped)
	p.playing[id] = playback{stop: stop, stopped: make(chan struct{})}

	p.run(func(context.Context) {
		defer p.forget(id)

		if err := p.play(playable, id); err != nil {
			p.logStop(playable, stoppedMessage, err)
		}
	})
}

// Discard refuses the Replay with id: it stops it if it is playing, keeps this run
// of the service from playing it, and makes the store keep none, trying until the
// store answers. It returns at once.
func (p *Producer) Discard(id domain.ReplayID) {
	p.mu.Lock()
	defer p.mu.Unlock()

	p.refused[id] = struct{}{}

	started, playing := p.playing[id]
	if playing {
		started.stop()
	}

	p.run(func(ctx context.Context) {
		if playing {
			<-started.stopped
		}

		if err := p.persist(ctx, "discard the refused replay", func(ctx context.Context) error {
			return p.replays.Discard(ctx, id)
		}); err != nil {
			p.logStop(ctx, "refused replay not discarded", err)
		}
	})
}

// Shutdown stops every Replay where it is and waits for them until ctx is done.
// The next run of the service resumes them.
func (p *Producer) Shutdown(ctx context.Context) error {
	p.mu.Lock()
	p.stop()
	p.mu.Unlock()

	done := make(chan struct{})

	go func() {
		defer close(done)

		p.running.Wait()
	}()

	select {
	case <-done:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (p *Producer) run(work func(ctx context.Context)) {
	if p.stopped.Err() == nil {
		p.running.Go(func() { work(p.stopped) })
	}
}

func (p *Producer) forget(id domain.ReplayID) {
	p.mu.Lock()
	defer p.mu.Unlock()

	p.playing[id].stop()
	close(p.playing[id].stopped)
	delete(p.playing, id)
}

func (p *Producer) play(ctx context.Context, id domain.ReplayID) error {
	var replay domain.Replay

	if err := p.persist(ctx, "read the replay", func(ctx context.Context) (err error) {
		replay, err = p.replays.Get(ctx, id)

		return err
	}); err != nil || !replay.State.Active() {
		return err
	}

	attendance := p.audience.Watch(id)
	defer attendance.Close()

	err := p.perform(ctx, &replay, attendance)
	if err == nil || ctx.Err() != nil {
		return err
	}

	p.logStop(ctx, stoppedMessage, fmt.Errorf("replay of match %s: %w", replay.Match, err))

	return p.keep(ctx, &replay, replay.Ended())
}

type script struct {
	events []domain.MatchEvent
	pace   *domain.Pace
	left   time.Time
}

func (p *Producer) perform(ctx context.Context, replay *domain.Replay, attendance *domain.Attendance) error {
	var script script

	for {
		if !attendance.Present() {
			if err := p.keep(ctx, replay, replay.Paused()); err != nil {
				return err
			}
		}

		watched, err := attendance.Await(ctx, p.abandonedAfter)
		if err != nil {
			return err
		}

		if !watched {
			return p.keep(ctx, replay, replay.Ended())
		}

		if err := p.keep(ctx, replay, replay.Resumed()); err != nil {
			return err
		}

		if left, err := p.publishWhileWatched(ctx, replay, &script, attendance); !left {
			return err
		}
	}
}

func (p *Producer) publishWhileWatched(ctx context.Context, replay *domain.Replay, script *script, attendance *domain.Attendance) (left bool, err error) {
	watched, release := attendance.While(ctx)
	defer release()

	err = p.publishRest(ctx, watched, replay, script)
	if errors.Is(err, context.Canceled) && ctx.Err() == nil {
		script.left = p.clock.Now()

		return true, nil
	}

	return false, err
}

func (p *Producer) publishRest(ctx, watched context.Context, replay *domain.Replay, script *script) error {
	if err := p.rehearse(watched, *replay, script); err != nil {
		return err
	}

	for _, event := range script.events[min(replay.Position, len(script.events)):] {
		next := replay.PublishedNext()

		if err := p.clock.WaitUntil(watched, script.pace.DueAt(next.Position)); err != nil {
			return err
		}

		if err := p.persist(watched, "publish the match event", func(context.Context) error {
			if replay.Expired(p.clock.Now()) {
				return domain.ReplayNotFound(replay.ID)
			}

			ctx, cancel := context.WithTimeout(ctx, publishTimeout)
			defer cancel()

			return p.publisher.Publish(ctx, event)
		}); err != nil {
			return err
		}

		if err := p.keep(ctx, replay, next); err != nil {
			return err
		}

		script.pace.Reach(replay.Position, p.clock.Now())
	}

	return nil
}

func (p *Producer) rehearse(ctx context.Context, replay domain.Replay, script *script) error {
	if script.pace != nil {
		script.pace.Postpone(p.clock.Now().Sub(script.left))

		return nil
	}

	if err := p.persist(ctx, "read the match events", func(ctx context.Context) (err error) {
		script.events, err = p.matches.MatchEvents(ctx, replay.ID, replay.Reading)

		return err
	}); err != nil {
		return err
	}

	script.pace = domain.NewPace(script.events, replay.Speed, replay.Position, p.clock.Now())

	return nil
}

func (p *Producer) keep(ctx context.Context, replay *domain.Replay, next domain.Replay) error {
	if next.State == replay.State && next.Position == replay.Position {
		return nil
	}

	if err := p.persist(ctx, "save the progress of the replay", func(ctx context.Context) error {
		ctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), saveTimeout)
		defer cancel()

		return p.replays.SaveProgress(ctx, next)
	}); err != nil {
		return err
	}

	changed := next.State != replay.State
	*replay = next

	if changed {
		p.changed(replay.ID, replay.State)
	}

	return nil
}

func (p *Producer) persist(ctx context.Context, action string, attempt func(ctx context.Context) error) error {
	return domain.UntilAvailable(ctx, p.clock, attempt, func(delay time.Duration, cause error) {
		p.logger.WarnContext(ctx, "dependency out, trying again", slog.String("action", action),
			slog.Duration("delay", delay), slog.Any("error", cause))
	})
}

func (p *Producer) logStop(ctx context.Context, message string, err error) {
	if ctx.Err() == nil {
		p.logger.ErrorContext(ctx, message, slog.Any("error", err))
	}
}
