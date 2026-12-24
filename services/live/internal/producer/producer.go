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
	publishGrace   = time.Second
	commandTimeout = 3 * time.Second

	stoppedMessage = "replay stopped"
)

var errStopping = errors.New("the service is stopping")

// Producer publishes the events of the active Replays, each one at its Pace and
// only while its Audience has a viewer: it pauses a Replay that nobody watches, ends
// one that nobody watched for too long or that cannot go on, and obeys the commands
// of the viewers. It is the only one that changes the state of a Replay, and keeps
// the Roster told of it. It keeps the position of a Replay after each event the
// publisher confirms and before the next one, so that a Replay whose service
// crashed goes on from there, maybe repeating one event. A dependency that is out
// holds the Replays until it is back. Shutdown stops it.
type Producer struct {
	matches   domain.MatchSource
	replays   domain.ReplayStore
	publisher domain.MatchEventPublisher
	audience  *domain.Audience
	roster    *domain.Roster
	clock     domain.Clock
	logger    *slog.Logger

	abandonedAfter time.Duration
	published      func(domain.ReplayID, int)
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
	orders  *mailbox
}

// New returns a Producer that plays nothing until Resume or Start. It ends a Replay
// that nobody watched for abandonedAfter, and recalls roster. It tells published the
// index of each event once the publisher confirms it, and changed each new state of a
// Replay once the store keeps it. Neither may block.
func New(matches domain.MatchSource, replays domain.ReplayStore, publisher domain.MatchEventPublisher, audience *domain.Audience, roster *domain.Roster,
	clock domain.Clock, logger *slog.Logger, abandonedAfter time.Duration,
	published func(domain.ReplayID, int), changed func(domain.ReplayID, domain.ReplayState),
) *Producer {
	stopped, stop := context.WithCancel(context.Background())

	return &Producer{
		matches: matches, replays: replays, publisher: publisher, audience: audience, roster: roster, clock: clock, logger: logger,
		abandonedAfter: abandonedAfter, published: published, changed: changed,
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
		err := p.persist(ctx, "list the active replays", p.roster.Recall)
		if err != nil {
			p.logStop(ctx, "active replays not resumed", err)

			return
		}

		for _, id := range p.roster.Active() {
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
	orders := newMailbox()
	p.playing[id] = playback{stop: stop, stopped: make(chan struct{}), orders: orders}

	p.run(func(context.Context) {
		defer p.forget(id)

		if err := p.play(playable, id, orders); err != nil {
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
	p.roster.Remove(id)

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

// Command makes the Replay with id obey command and returns it once the store keeps
// it so. It fails within three seconds, with a DomainError: ReplayNotFoundCode,
// ReplayNotActiveCode, or DependencyUnavailableCode when it could not tell in time
// or the service is stopping, and then the Replay may still obey.
func (p *Producer) Command(ctx context.Context, id domain.ReplayID, command domain.ReplayCommand) (domain.Replay, error) {
	ctx, cancel := context.WithTimeout(ctx, commandTimeout)
	defer cancel()

	for {
		obeyed, answered, err := p.place(ctx, id, command)
		if answered || err != nil {
			return obeyed, err
		}

		if err := p.startActive(ctx, id, command); err != nil {
			return domain.Replay{}, err
		}
	}
}

func (p *Producer) place(ctx context.Context, id domain.ReplayID, command domain.ReplayCommand) (obeyed domain.Replay, answered bool, err error) {
	p.mu.Lock()
	started, playing := p.playing[id]
	p.mu.Unlock()

	placed := order{ctx: ctx, command: command, answer: make(chan answer, 1)}

	if playing {
		started.orders.place(placed)

		select {
		case got := <-placed.answer:
			return got.replay, true, got.err
		case <-started.stopped:
		case <-ctx.Done():
		case <-p.stopped.Done():
		}
	}

	select {
	case got := <-placed.answer:
		return got.replay, true, got.err
	default:
	}

	if p.stopped.Err() != nil {
		return domain.Replay{}, false, domain.DependencyUnavailable(errStopping)
	}

	if ctx.Err() != nil {
		return domain.Replay{}, false, domain.DependencyUnavailable(ctx.Err())
	}

	return domain.Replay{}, false, nil
}

func (p *Producer) startActive(ctx context.Context, id domain.ReplayID, command domain.ReplayCommand) error {
	p.mu.Lock()
	_, refused := p.refused[id]
	p.mu.Unlock()

	if refused {
		return domain.ReplayNotFound(id)
	}

	replay, err := p.replays.Get(ctx, id)
	if err != nil {
		return err
	}

	if _, err := replay.Obey(command); err != nil {
		return err
	}

	if err := p.roster.Recall(ctx); err != nil {
		return err
	}

	p.Start(id)

	return nil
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

func (p *Producer) play(ctx context.Context, id domain.ReplayID, orders *mailbox) error {
	var replay domain.Replay

	if err := p.persevere(ctx, orders, "read the replay", func(ctx context.Context) (err error) {
		replay, err = p.replays.Get(ctx, id)

		return err
	}); err != nil {
		if ctx.Err() != nil {
			return err
		}

		p.roster.Remove(id)

		return errReplayGone
	}

	attendance := p.audience.Watch(id)
	defer attendance.Close()

	playing := &performance{Producer: p, replay: replay, attendance: attendance, orders: orders}

	err := playing.perform(ctx)
	if err == nil || ctx.Err() != nil {
		return err
	}

	p.logStop(ctx, stoppedMessage, fmt.Errorf("replay of match %s: %w", replay.Match, err))

	return playing.keep(ctx, playing.replay.Ended())
}

func (p *Producer) persevere(ctx context.Context, orders *mailbox, action string, attempt func(ctx context.Context) error) error {
	for {
		undisturbed, release := orders.untilNextArrival(ctx)
		err := p.persist(undisturbed, action, attempt)

		release()

		if !isInterruption(ctx, err) {
			return err
		}
	}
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
