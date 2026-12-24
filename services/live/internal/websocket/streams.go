// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package websocket

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"sync"
	"time"

	"github.com/coder/websocket"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	pageSize     = 200
	writeTimeout = 5 * time.Second
	pingInterval = 15 * time.Second
	pongTimeout  = 10 * time.Second
	closeGrace   = 2 * time.Second
)

// Streams sends to each viewer of a Replay the messages ReplayMessage of
// contracts/live/openapi.yaml describes: what the stores already have, and then
// what Notify, StateChanged and GapChanged tell. Every open stream is a viewer in the Audience.
// Shutdown ends them all.
type Streams struct {
	audience  *domain.Audience
	replays   domain.ReplayStore
	events    domain.MatchEventStore
	clock     domain.Clock
	logger    *slog.Logger
	missing   func(id domain.ReplayID) int
	delivered func(ctx context.Context, publishedAt, deliveredAt time.Time)

	mu       sync.Mutex
	stopping bool
	viewers  map[domain.ReplayID]map[*viewer]struct{}
	serving  sync.WaitGroup
}

// New returns Streams without viewers. They ask missing for the last number of missing
// events GapChanged was told of a Replay, and tell delivered when each event that
// Notify told was published and when a viewer got it, if Notify knew the first.
func New(audience *domain.Audience, replays domain.ReplayStore, events domain.MatchEventStore, clock domain.Clock, logger *slog.Logger,
	missing func(id domain.ReplayID) int, delivered func(ctx context.Context, publishedAt, deliveredAt time.Time),
) *Streams {
	return &Streams{
		audience: audience, replays: replays, events: events, clock: clock, logger: logger, missing: missing, delivered: delivered,
		viewers: map[domain.ReplayID]map[*viewer]struct{}{},
	}
}

// Notify tells the viewers of its Replay an event the store already has. It never
// blocks: a viewer too slow to take it is disconnected, and reads it from the store
// when it comes back.
func (s *Streams) Notify(ctx context.Context, published domain.Publication) {
	s.tell(published.Event.Replay, notice{ctx: context.WithoutCancel(ctx), published: published})
}

// StateChanged tells the viewers of the Replay with id its new state, as Notify does.
func (s *Streams) StateChanged(id domain.ReplayID, state domain.ReplayState) {
	s.tell(id, notice{state: state})
}

// GapChanged tells the viewers of the Replay with id how many of its events are
// missing, as Notify does.
func (s *Streams) GapChanged(id domain.ReplayID, missing int) {
	s.tell(id, notice{missing: &missing})
}

func (s *Streams) tell(id domain.ReplayID, told notice) {
	s.mu.Lock()
	defer s.mu.Unlock()

	for viewer := range s.viewers[id] {
		viewer.tell(told)
	}
}

// Serve upgrades r, a valid handshake whose origin was already checked, and sends
// the events of the Replay with id after the index after until the viewer leaves,
// the Replay expires or Shutdown is called.
func (s *Streams) Serve(w http.ResponseWriter, r *http.Request, id domain.ReplayID, after int) {
	conn, err := websocket.Accept(w, r, &websocket.AcceptOptions{InsecureSkipVerify: true})
	if err != nil {
		s.logger.WarnContext(r.Context(), "stream not opened", slog.Any("error", err))

		return
	}

	viewer, admitted := s.admit(context.WithoutCancel(r.Context()), id, conn)
	if !admitted {
		_ = conn.Close(serviceStopping.code, serviceStopping.reason)

		return
	}
	defer s.serving.Done()

	err = s.stream(viewer, id, after)
	s.dismiss(id, viewer)
	s.logEnd(r.Context(), err)
	viewer.close(err)
}

func (s *Streams) admit(ctx context.Context, id domain.ReplayID, conn *websocket.Conn) (*viewer, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()

	if s.stopping {
		return nil, false
	}

	s.serving.Add(1)

	admitted := newViewer(ctx, conn, s.audience.Join(id))
	if s.viewers[id] == nil {
		s.viewers[id] = map[*viewer]struct{}{}
	}

	s.viewers[id][admitted] = struct{}{}

	return admitted, true
}

func (s *Streams) dismiss(id domain.ReplayID, gone *viewer) {
	s.mu.Lock()
	defer s.mu.Unlock()

	gone.leave()
	delete(s.viewers[id], gone)

	if len(s.viewers[id]) == 0 {
		delete(s.viewers, id)
	}
}

func (s *Streams) stream(v *viewer, id domain.ReplayID, after int) error {
	replay, err := s.replays.Get(v.ctx, id)
	if err != nil {
		return v.whyEnded(err)
	}

	v.attend(func() {
		if s.clock.WaitUntil(v.ctx, replay.ExpiresAt) == nil {
			v.end(replayExpired)
		}
	})

	v.missing = s.missing(id)

	if v.tally, err = s.events.ScoreboardEvents(v.ctx, id, domain.MaxIndex); err != nil {
		return v.whyEnded(err)
	}

	if err := v.send(snapshotOf(replay.State, domain.ScoreboardAt(domain.MaxIndex, v.tally), v.missing)); err != nil {
		return err
	}

	if err := s.catchUp(v, id, after); err != nil {
		return err
	}

	if err := v.send(gapOf(v.missing)); err != nil {
		return err
	}

	for {
		select {
		case <-v.ctx.Done():
			return context.Cause(v.ctx)
		case told := <-v.told:
			if err := s.pass(v, id, told); err != nil {
				return err
			}
		}
	}
}

func (s *Streams) catchUp(v *viewer, id domain.ReplayID, after int) error {
	for after < domain.MaxIndex {
		page, err := s.events.Events(v.ctx, id, after+1, domain.MaxIndex, pageSize)
		if err != nil {
			return v.whyEnded(err)
		}

		for _, event := range page {
			if err := v.sendEvent(event); err != nil {
				return err
			}

			after = event.Index
		}

		if len(page) < pageSize {
			break
		}
	}

	return nil
}

func (s *Streams) pass(v *viewer, id domain.ReplayID, told notice) error {
	switch {
	case told.state != "":
		return v.send(stateOf(told.state))
	case told.missing != nil:
		return s.passGap(v, id, *told.missing)
	}

	if err := v.sendEvent(told.published.Event); err != nil {
		return err
	}

	if !told.published.At.IsZero() {
		s.delivered(told.ctx, told.published.At, s.clock.Now())
	}

	return nil
}

func (s *Streams) passGap(v *viewer, id domain.ReplayID, missing int) error {
	if missing == v.missing || missing != s.missing(id) {
		return nil
	}

	v.missing = missing

	return v.send(gapOf(missing))
}

func (s *Streams) logEnd(ctx context.Context, err error) {
	var (
		expected ending
		refused  *domain.DomainError
	)

	switch {
	case errors.As(err, &expected):
		s.logger.InfoContext(ctx, "stream ended", slog.String("reason", expected.reason))
	case errors.As(err, &refused):
		s.logger.WarnContext(ctx, "stream ended by a refusal", slog.String("code", string(refused.Code())), slog.Any("error", errors.Unwrap(refused)))
	default:
		s.logger.ErrorContext(ctx, "stream failed", slog.Any("error", err))
	}
}

// Shutdown ends every stream and waits for them until ctx is done, but no longer
// than two seconds for the browsers that do not answer.
func (s *Streams) Shutdown(ctx context.Context) error {
	s.mu.Lock()
	s.stopping = true

	for _, viewers := range s.viewers {
		for viewer := range viewers {
			viewer.end(serviceStopping)
		}
	}
	s.mu.Unlock()

	done := make(chan struct{})

	go func() {
		defer close(done)

		s.serving.Wait()
	}()

	grace := time.NewTimer(closeGrace)
	defer grace.Stop()

	select {
	case <-done:
		return nil
	case <-grace.C:
		s.logger.WarnContext(ctx, "streams left without their goodbye")

		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}
