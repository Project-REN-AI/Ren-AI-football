// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"errors"
)

// Replays creates and reads the Replays of the Matches of a MatchSource, kept
// in a ReplayStore, and reads their events from a MatchEventStore.
type Replays struct {
	source MatchSource
	store  ReplayStore
	events MatchEventStore
	clock  Clock
	ids    ReplayIDGenerator
	roster *Roster
	player ReplayPlayer
}

// ReplayPlayer is what publishes the events of the Replays created. Start and
// Discard do not block: Start plays a Replay the store keeps, and Discard makes the
// store keep none with the id, as soon as it answers. Command returns the Replay
// once it obeyed and the store keeps it so, or a DomainError: ReplayNotFoundCode,
// ReplayNotActiveCode, or DependencyUnavailableCode when it could not tell in time,
// and the Replay may still obey.
type ReplayPlayer struct {
	Start   func(ReplayID)
	Discard func(ReplayID)
	Command func(context.Context, ReplayID, ReplayCommand) (Replay, error)
}

// NewReplays returns the Replays of the Matches of source, kept in store, limited
// by roster and played by player, whose events shown so far are in events.
func NewReplays(source MatchSource, store ReplayStore, events MatchEventStore, clock Clock, ids ReplayIDGenerator, roster *Roster, player ReplayPlayer) *Replays {
	return &Replays{source: source, store: store, events: events, clock: clock, ids: ids, roster: roster, player: player}
}

// Create keeps, starts and returns a new Replay of match at speed, from the latest
// versions of its Raw Records, or a DomainError of TooManyReplaysCode. When a
// DomainError of a port stops it, it discards what the store may have kept.
func (r *Replays) Create(ctx context.Context, match MatchID, speed Speed) (Replay, error) {
	id := r.ids.NewReplayID()
	if err := r.roster.Admit(ctx, id); err != nil {
		return Replay{}, err
	}

	enrolled := false

	defer func() {
		if !enrolled {
			r.roster.Remove(id)
		}
	}()

	reading, err := r.source.LatestReading(ctx, match)
	if err != nil {
		return Replay{}, err
	}

	events, err := r.source.MatchEvents(ctx, id, reading)
	if err != nil {
		return Replay{}, err
	}

	replay := newReplay(id, match, reading, speed, len(events), r.clock.Now())
	if err := r.store.Create(ctx, replay); err != nil {
		r.player.Discard(id)

		return Replay{}, err
	}

	r.roster.Enrol(replay)

	enrolled = true

	r.player.Start(replay.ID)

	return replay, nil
}

// Command makes the Replay with id obey command and returns it, or fails as the
// Command of the ReplayPlayer.
func (r *Replays) Command(ctx context.Context, id ReplayID, command ReplayCommand) (Replay, error) {
	return r.player.Command(ctx, id, command)
}

// Get returns the Replay with id, or a DomainError of ReplayNotFoundCode.
func (r *Replays) Get(ctx context.Context, id ReplayID) (Replay, error) {
	return r.store.Get(ctx, id)
}

// Events returns, in the order of their index, the first limit events the Replay
// with id has shown whose index is from first to last, both included, or a
// DomainError of ReplayNotFoundCode.
func (r *Replays) Events(ctx context.Context, id ReplayID, first, last, limit int) ([]MatchEvent, error) {
	if _, err := r.store.Get(ctx, id); err != nil {
		return nil, err
	}

	return r.events.Events(ctx, id, first, last, limit)
}

// ScoreboardAt returns the Scoreboard at the event of index of the Replay with id,
// from the events it has shown, or a DomainError of ReplayNotFoundCode.
func (r *Replays) ScoreboardAt(ctx context.Context, id ReplayID, index int) (Scoreboard, error) {
	if _, err := r.store.Get(ctx, id); err != nil {
		return Scoreboard{}, err
	}

	events, err := r.events.ScoreboardEvents(ctx, id, index)
	if err != nil {
		return Scoreboard{}, err
	}

	return ScoreboardAt(index, events), nil
}

// Replayable tells whether match has what a Replay reads, without reading its
// events: Create still refuses a Match whose events do not translate.
func (r *Replays) Replayable(ctx context.Context, match MatchID) (bool, error) {
	_, err := r.source.LatestReading(ctx, match)

	var refused *DomainError
	if errors.As(err, &refused) && refused.Code() == MatchNotReplayableCode {
		return false, nil
	}

	return err == nil, err
}
