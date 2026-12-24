// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package reconciler compares what the Replays published with what was stored, and
// their final Scoreboard with the result of the Match.
package reconciler

import (
	"context"
	"log/slog"
	"sync"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type Ports struct {
	Replays domain.ReplayStore
	Events  domain.MatchEventStore
	// Results is nil when no Scoreboard is to be checked.
	Results domain.MatchResultSource
	Clock   domain.Clock
}

// Settings are the times domain.GapAfter and domain.CheckAfter describe.
type Settings struct {
	GapAfter   time.Duration
	CheckAfter time.Duration
}

// Observer is told what the Reconciler finds. Its functions must neither block nor
// call the Reconciler.
type Observer struct {
	// GapChanged is told, in order, each new number of missing events of a Replay.
	GapChanged func(id domain.ReplayID, missing int)
	// Found is told, before the change of the gap, each event that counted as missing
	// and yet was in the store.
	Found func(ctx context.Context, event domain.MatchEvent)
}

// Reconciler counts the missing events of every Replay that did not expire. It compares
// the Scoreboard of a completed one with the MatchResult once every event is stored, or
// CheckAfter later with what there is, and again at each event stored from then on.
type Reconciler struct {
	ports    Ports
	settings Settings
	logger   *slog.Logger
	observer Observer

	stop     context.CancelFunc
	stopped  context.Context
	mu       sync.Mutex
	followed map[domain.ReplayID]*followed
	running  sync.WaitGroup
}

// New returns a Reconciler that follows nothing until Start.
func New(ports Ports, settings Settings, logger *slog.Logger) *Reconciler {
	stopped, stop := context.WithCancel(context.Background())

	return &Reconciler{
		ports: ports, settings: settings, logger: logger,
		stop: stop, stopped: stopped, followed: map[domain.ReplayID]*followed{},
	}
}

// Start tells observer what it finds from now on and follows, without waiting for the
// store to answer, every Replay a former run of the service left. Call it once, before
// anything is told to the Reconciler.
func (r *Reconciler) Start(observer Observer) {
	r.mu.Lock()
	defer r.mu.Unlock()

	r.observer = observer
	r.run(func() {
		var standings []domain.ReplayStanding

		if err := r.persist(r.stopped, "list the replays to count their missing events", func(ctx context.Context) (err error) {
			standings, err = r.ports.Replays.Standings(ctx)

			return err
		}); err != nil {
			r.logFailure(r.stopped, "missing events of the former run not counted", err)

			return
		}

		r.mu.Lock()
		defer r.mu.Unlock()

		for _, standing := range standings {
			r.follow(standing.ID)
		}
	})
}

// Published tells that the event of index of the Replay with id was published now. It
// does not block.
func (r *Reconciler) Published(id domain.ReplayID, index int) {
	r.mu.Lock()
	defer r.mu.Unlock()

	replay := r.follow(id)
	replay.ledger.Published(index, r.ports.Clock.Now())
	replay.turnOver()
}

// Stored tells that the store has the event of index of the Replay with id, once its
// viewers were told of the event. It does not block.
func (r *Reconciler) Stored(id domain.ReplayID, index int) {
	r.mu.Lock()
	defer r.mu.Unlock()

	replay := r.follow(id)
	if replay.ledger.Stored(index) {
		replay.unchecked = true
		r.recount(replay, r.ports.Clock.Now())
		replay.turnOver()
	}
}

// StateChanged tells the state the Replay with id is in from now on. It does not
// block.
func (r *Reconciler) StateChanged(id domain.ReplayID, state domain.ReplayState) {
	r.mu.Lock()
	defer r.mu.Unlock()

	r.follow(id).enter(state, r.ports.Clock.Now().Add(r.settings.CheckAfter))
}

// Missing returns how many events of the Replay with id are missing, the last number
// GapChanged was told, or 0 before that.
func (r *Reconciler) Missing(id domain.ReplayID) int {
	r.mu.Lock()
	defer r.mu.Unlock()

	if replay, known := r.followed[id]; known {
		return replay.missing
	}

	return 0
}

// MissingEvents returns how many events of all the Replays are missing.
func (r *Reconciler) MissingEvents() int {
	r.mu.Lock()
	defer r.mu.Unlock()

	total := 0
	for _, replay := range r.followed {
		total += replay.missing
	}

	return total
}

// Diverging returns how many Replays of each Match diverge from its result, without
// the Matches of which none does.
func (r *Reconciler) Diverging() map[domain.MatchID]int {
	r.mu.Lock()
	defer r.mu.Unlock()

	diverging := map[domain.MatchID]int{}

	for _, replay := range r.followed {
		if replay.divergence != (divergence{}) {
			diverging[replay.match]++
		}
	}

	return diverging
}

// Shutdown stops following and waits until ctx is done. What was found stays readable.
func (r *Reconciler) Shutdown(ctx context.Context) error {
	r.mu.Lock()
	r.stop()
	r.mu.Unlock()

	done := make(chan struct{})

	go func() {
		defer close(done)

		r.running.Wait()
	}()

	select {
	case <-done:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (r *Reconciler) run(work func()) {
	if r.stopped.Err() == nil {
		r.running.Go(work)
	}
}

func (r *Reconciler) persist(ctx context.Context, action string, attempt func(ctx context.Context) error) error {
	return domain.UntilAvailable(ctx, r.ports.Clock, attempt, func(delay time.Duration, cause error) {
		r.logger.WarnContext(ctx, "dependency out, trying again", slog.String("action", action),
			slog.Duration("delay", delay), slog.Any("error", cause))
	})
}

func (r *Reconciler) logFailure(ctx context.Context, message string, err error) {
	if ctx.Err() == nil {
		r.logger.ErrorContext(ctx, message, slog.Any("error", err))
	}
}
