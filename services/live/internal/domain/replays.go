// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"errors"
)

// Replays creates and reads the Replays of the Matches of a MatchSource, kept
// in a ReplayStore.
type Replays struct {
	source MatchSource
	store  ReplayStore
	clock  Clock
	ids    ReplayIDGenerator
}

// NewReplays returns the Replays of the Matches of source, kept in store.
func NewReplays(source MatchSource, store ReplayStore, clock Clock, ids ReplayIDGenerator) *Replays {
	return &Replays{source: source, store: store, clock: clock, ids: ids}
}

// Create keeps and returns a new Replay of match, from the latest versions of
// its Raw Records. It keeps none when a DomainError of a port stops it.
func (r *Replays) Create(ctx context.Context, match MatchID) (Replay, error) {
	reading, err := r.source.LatestReading(ctx, match)
	if err != nil {
		return Replay{}, err
	}

	id := r.ids.NewReplayID()

	events, err := r.source.MatchEvents(ctx, id, reading)
	if err != nil {
		return Replay{}, err
	}

	replay := newReplay(id, match, reading, len(events), r.clock.Now())
	if err := r.store.Create(ctx, replay); err != nil {
		return Replay{}, err
	}

	return replay, nil
}

// Get returns the Replay with id, or a DomainError of ReplayNotFoundCode.
func (r *Replays) Get(ctx context.Context, id ReplayID) (Replay, error) {
	return r.store.Get(ctx, id)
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
