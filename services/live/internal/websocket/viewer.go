// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package websocket

import (
	"context"
	"encoding/json/v2"
	"errors"
	"slices"
	"sync"
	"time"

	"github.com/coder/websocket"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const queueSize = 512

type ending struct {
	code   websocket.StatusCode
	reason string
}

func (e ending) Error() string { return e.reason }

var (
	replayExpired   = ending{websocket.StatusNormalClosure, "the replay expired"}
	serviceStopping = ending{websocket.StatusGoingAway, "the service is stopping"}
	viewerSpoke     = ending{websocket.StatusPolicyViolation, "the stream takes no message"}
	viewerSlow      = ending{websocket.StatusTryAgainLater, "too slow, connect again"}
	storeOut        = ending{websocket.StatusTryAgainLater, "a dependency is out, connect again"}
	viewerGone      = ending{websocket.StatusAbnormalClosure, "the viewer is gone"}
)

type notice struct {
	ctx       context.Context
	published domain.Publication
	state     domain.ReplayState
	missing   *int
}

type viewer struct {
	conn      *websocket.Conn
	leave     func()
	ctx       context.Context
	end       context.CancelCauseFunc
	told      chan notice
	tally     []domain.MatchEvent
	missing   int
	attending sync.WaitGroup
}

func newViewer(ctx context.Context, conn *websocket.Conn, leave func()) *viewer {
	ctx, end := context.WithCancelCause(ctx)
	v := &viewer{conn: conn, leave: leave, ctx: ctx, end: end, told: make(chan notice, queueSize)}

	v.attend(v.listen)
	v.attend(v.keepAlive)

	return v
}

func (v *viewer) attend(work func()) {
	v.attending.Go(work)
}

func (v *viewer) listen() {
	if _, _, err := v.conn.Reader(context.WithoutCancel(v.ctx)); err != nil {
		v.end(viewerGone)

		return
	}

	v.end(viewerSpoke)
}

func (v *viewer) keepAlive() {
	ticker := time.NewTicker(pingInterval)
	defer ticker.Stop()

	for {
		select {
		case <-v.ctx.Done():
			return
		case <-ticker.C:
		}

		if err := v.within(pongTimeout, v.conn.Ping); err != nil {
			v.end(viewerGone)

			return
		}
	}
}

func (v *viewer) tell(told notice) {
	select {
	case v.told <- told:
	default:
		v.end(viewerSlow)
	}
}

func (v *viewer) sendEvent(event domain.MatchEvent) error {
	if event.ChangesScoreboard() && !slices.ContainsFunc(v.tally, func(counted domain.MatchEvent) bool { return counted.Index == event.Index }) {
		v.tally = append(v.tally, event)
	}

	return v.send(eventOf(event, domain.ScoreboardAt(event.Index, v.tally)))
}

func (v *viewer) send(message any) error {
	if v.ctx.Err() != nil {
		return context.Cause(v.ctx)
	}

	content, err := json.Marshal(message)
	if err != nil {
		return err
	}

	if err := v.within(writeTimeout, func(ctx context.Context) error {
		return v.conn.Write(ctx, websocket.MessageText, content)
	}); err != nil {
		v.end(viewerGone)

		return context.Cause(v.ctx)
	}

	return nil
}

func (v *viewer) within(timeout time.Duration, attempt func(ctx context.Context) error) error {
	ctx, cancel := context.WithTimeout(context.WithoutCancel(v.ctx), timeout)
	defer cancel()

	return attempt(ctx)
}

func (v *viewer) whyEnded(err error) error {
	if v.ctx.Err() != nil {
		return context.Cause(v.ctx)
	}

	return err
}

func (v *viewer) close(err error) {
	last := endingOf(err)
	v.end(last)

	if last == viewerGone {
		_ = v.conn.CloseNow()
	} else {
		_ = v.conn.Close(last.code, last.reason)
	}

	v.attending.Wait()
}

func endingOf(err error) ending {
	var (
		known   ending
		refused *domain.DomainError
	)

	switch {
	case errors.As(err, &known):
		return known
	case errors.As(err, &refused) && refused.Code() == domain.ReplayNotFoundCode:
		return replayExpired
	case errors.As(err, &refused) && refused.Code() == domain.DependencyUnavailableCode:
		return storeOut
	default:
		return ending{websocket.StatusInternalError, "the service failed"}
	}
}
