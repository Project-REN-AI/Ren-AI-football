// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package reconciler

import (
	"context"
	"fmt"
	"log/slog"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type divergence struct {
	scoreboard string
	result     string
}

func (r *Reconciler) checkScoreboard(replay *followed) {
	for replay.ctx.Err() == nil {
		turned, until, due := r.nextCheck(replay)
		if !due {
			r.rest(replay.ctx, turned, until)

			continue
		}

		if err := r.check(replay); err != nil {
			r.logFailure(replay.ctx, "scoreboard not checked against the result", err)
		}
	}
}

func (r *Reconciler) nextCheck(replay *followed) (turned context.Context, until time.Time, due bool) {
	r.mu.Lock()
	defer r.mu.Unlock()

	now := r.ports.Clock.Now()
	if !replay.recalled || replay.state != domain.ReplayCompleted || !replay.unchecked {
		return replay.turned, now.Add(longestRest), false
	}

	return replay.turned, replay.checkBy, replay.ledger.Settled() || !now.Before(replay.checkBy)
}

func (r *Reconciler) check(replay *followed) error {
	var (
		result domain.MatchResult
		known  bool
		events []domain.MatchEvent
	)

	err := r.persist(replay.ctx, "read the result of the match", func(ctx context.Context) (err error) {
		result, known, err = r.ports.Results.Result(ctx, replay.match)

		return err
	})

	r.mu.Lock()
	replay.unchecked = false
	r.mu.Unlock()

	if err != nil {
		return err
	}

	if known {
		if err := r.persist(replay.ctx, "read the final scoreboard", func(ctx context.Context) (err error) {
			events, err = r.ports.Events.ScoreboardEvents(ctx, replay.id, domain.MaxIndex)

			return err
		}); err != nil {
			return err
		}
	}

	r.conclude(replay, known, result, domain.ScoreboardAt(domain.MaxIndex, events))

	return nil
}

func (r *Reconciler) conclude(replay *followed, known bool, result domain.MatchResult, scoreboard domain.Scoreboard) {
	compared := divergence{scoreboard: textOf(scoreboard), result: textOf(result.Scoreboard())}

	var found divergence
	if known && !result.Agrees(scoreboard) {
		found = compared
	}

	r.mu.Lock()
	expired, before := replay.expired(r.ports.Clock.Now()), replay.divergence

	if !expired {
		replay.divergence = found
	}
	r.mu.Unlock()

	if expired || !known || found == before {
		return
	}

	level, message := slog.LevelInfo, "scoreboard agrees with the result again"
	if found != (divergence{}) {
		level, message = slog.LevelWarn, "scoreboard diverges from the result"
	}

	r.logger.LogAttrs(replay.ctx, level, message, slog.String("match", string(replay.match)),
		slog.String("scoreboard", compared.scoreboard), slog.String("result", compared.result))
}

func textOf(scoreboard domain.Scoreboard) string {
	text := fmt.Sprintf("%d-%d", scoreboard.Home, scoreboard.Away)
	if shootout := scoreboard.PenaltyShootout; shootout != nil {
		text += fmt.Sprintf(" (%d-%d)", shootout.Home, shootout.Away)
	}

	return text
}
