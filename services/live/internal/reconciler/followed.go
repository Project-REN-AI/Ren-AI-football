// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package reconciler

import (
	"context"
	"slices"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	rereadInterval = 10 * time.Second
	longestRest    = time.Hour
)

type followed struct {
	id     domain.ReplayID
	ctx    context.Context
	forget context.CancelFunc
	turned context.Context
	turn   context.CancelFunc

	ledger    *domain.Ledger
	missing   int
	match     domain.MatchID
	expiresAt time.Time
	recalled  bool

	state      domain.ReplayState
	checkBy    time.Time
	unchecked  bool
	divergence divergence
}

func (r *Reconciler) follow(id domain.ReplayID) *followed {
	if replay, known := r.followed[id]; known {
		return replay
	}

	ctx, forget := context.WithCancel(r.stopped)
	replay := &followed{id: id, ctx: ctx, forget: forget, ledger: domain.NewLedger(r.settings.GapAfter), unchecked: true}
	replay.turnOver()
	r.followed[id] = replay

	r.run(func() { r.watchGap(replay) })
	r.run(func() { r.readStore(replay) })

	if r.ports.Results != nil {
		r.run(func() { r.checkScoreboard(replay) })
	}

	return replay
}

func (r *Reconciler) forget(replay *followed) {
	replay.forget()
	delete(r.followed, replay.id)
}

func (f *followed) turnOver() {
	if f.turn != nil {
		f.turn()
	}

	f.turned, f.turn = context.WithCancel(context.Background())
}

func (f *followed) enter(state domain.ReplayState, checkBy time.Time) {
	f.state, f.checkBy = state, checkBy
	f.turnOver()
}

func (f *followed) expired(now time.Time) bool {
	return f.recalled && !now.Before(f.expiresAt)
}

func (r *Reconciler) rest(ctx, turned context.Context, until time.Time) {
	undisturbed, release := domain.UntilEither(ctx, turned)
	defer release()

	_ = r.ports.Clock.WaitUntil(undisturbed, until)
}

func (r *Reconciler) watchGap(replay *followed) {
	for replay.ctx.Err() == nil {
		turned, until := r.updateGap(replay)
		r.rest(replay.ctx, turned, until)
	}
}

func (r *Reconciler) updateGap(replay *followed) (turned context.Context, until time.Time) {
	r.mu.Lock()
	defer r.mu.Unlock()

	now := r.ports.Clock.Now()
	if replay.expired(now) {
		r.forget(replay)

		return replay.turned, now
	}

	r.recount(replay, now)

	until = now.Add(longestRest)
	if next, any := replay.ledger.NextMissingAt(now); any && next.Before(until) {
		until = next
	}

	if replay.recalled && replay.expiresAt.Before(until) {
		until = replay.expiresAt
	}

	return replay.turned, until
}

func (r *Reconciler) recount(replay *followed, now time.Time) {
	if missing := replay.ledger.Missing(now); missing != replay.missing {
		replay.missing = missing
		r.observer.GapChanged(replay.id, missing)
		replay.turnOver()
	}
}

func (r *Reconciler) readStore(replay *followed) {
	if err := r.recall(replay); err != nil {
		if replay.ctx.Err() == nil {
			r.mu.Lock()
			r.forget(replay)
			r.mu.Unlock()
		}

		return
	}

	for replay.ctx.Err() == nil {
		turned, lacking := r.lacking(replay)
		if !lacking {
			r.rest(replay.ctx, turned, r.ports.Clock.Now().Add(longestRest))

			continue
		}

		if _, err := r.findMissing(replay); err != nil {
			r.logFailure(replay.ctx, "missing events not read again", err)
		}

		_ = r.ports.Clock.WaitUntil(replay.ctx, r.ports.Clock.Now().Add(rereadInterval))
	}
}

func (r *Reconciler) lacking(replay *followed) (turned context.Context, lacking bool) {
	r.mu.Lock()
	defer r.mu.Unlock()

	return replay.turned, replay.missing > 0
}

func (r *Reconciler) recall(replay *followed) error {
	var kept domain.Replay

	if err := r.persist(replay.ctx, "read the replay to count its missing events", func(ctx context.Context) (err error) {
		kept, err = r.ports.Replays.Get(ctx, replay.id)

		return err
	}); err != nil {
		return err
	}

	stored, err := r.findMissing(replay)
	if err != nil {
		return err
	}

	r.mu.Lock()
	defer r.mu.Unlock()

	now := r.ports.Clock.Now()
	untold := replay.ledger.MissingIndexes(now.Add(r.settings.GapAfter))
	stored = slices.DeleteFunc(stored, func(index int) bool { return slices.Contains(untold, index) })
	replay.ledger.Recall(kept.Position, stored, now)

	replay.match, replay.expiresAt, replay.recalled = kept.Match, kept.ExpiresAt, true

	if replay.state == "" {
		replay.enter(kept.State, now.Add(r.settings.CheckAfter))
	}

	replay.turnOver()

	return nil
}

func (r *Reconciler) findMissing(replay *followed) (stored []int, err error) {
	if err := r.persist(replay.ctx, "read which match events are stored", func(ctx context.Context) (err error) {
		stored, err = r.ports.Events.StoredIndexes(ctx, replay.id)

		return err
	}); err != nil {
		return nil, err
	}

	r.mu.Lock()
	missing := replay.ledger.MissingIndexes(r.ports.Clock.Now())
	r.mu.Unlock()

	for _, index := range missing {
		if _, found := slices.BinarySearch(stored, index); !found {
			continue
		}

		if err := r.persist(replay.ctx, "read a stored match event", func(ctx context.Context) error {
			events, err := r.ports.Events.Events(ctx, replay.id, index, index, 1)
			for _, event := range events {
				r.observer.Found(ctx, event)
				r.Stored(replay.id, event.Index)
			}

			return err
		}); err != nil {
			return stored, err
		}
	}

	return stored, nil
}
