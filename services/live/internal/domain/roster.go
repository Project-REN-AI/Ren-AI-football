// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"fmt"
	"sync"
)

// TooManyReplaysCode is the ProblemCode of a creation above the limit of active
// Replays.
const TooManyReplaysCode ProblemCode = "live.too-many-replays"

// Roster knows the state of every Replay that did not expire, and keeps the active
// ones within a limit. It reads the ReplayStore once, so no Replay may be created
// or played before a Recall succeeded. It is safe for concurrent use.
type Roster struct {
	store ReplayStore
	clock Clock
	most  int

	mu        sync.Mutex
	recalled  bool
	standings map[ReplayID]ReplayStanding
	reserved  map[ReplayID]struct{}
}

// NewRoster returns the Roster of the Replays in store, which admits a Replay while
// fewer than most are active.
func NewRoster(store ReplayStore, clock Clock, most int) *Roster {
	return &Roster{store: store, clock: clock, most: most, standings: map[ReplayID]ReplayStanding{}, reserved: map[ReplayID]struct{}{}}
}

// Recall reads from the store the Replays a former run of the service left. Once it
// succeeded, it does nothing.
func (r *Roster) Recall(ctx context.Context) error {
	if r.hasRecalled() {
		return nil
	}

	standings, err := r.store.Standings(ctx)
	if err != nil {
		return err
	}

	r.mu.Lock()
	defer r.mu.Unlock()

	if r.recalled {
		return nil
	}

	for _, standing := range standings {
		r.standings[standing.ID] = standing
	}

	r.recalled = true

	return nil
}

func (r *Roster) hasRecalled() bool {
	r.mu.Lock()
	defer r.mu.Unlock()

	return r.recalled
}

// Admit recalls the Replays and reserves a place for a new one with id, until Enrol
// or Remove, or returns a DomainError of TooManyReplaysCode when there is none.
func (r *Roster) Admit(ctx context.Context, id ReplayID) error {
	if err := r.Recall(ctx); err != nil {
		return err
	}

	r.mu.Lock()
	defer r.mu.Unlock()

	if len(r.active())+len(r.reserved) >= r.most {
		return NewDomainError(TooManyReplaysCode, fmt.Sprintf("The service plays at most %d Replays at the same time.", r.most))
	}

	r.reserved[id] = struct{}{}

	return nil
}

// Enrol gives replay, which the store keeps, the place Admit reserved.
func (r *Roster) Enrol(replay Replay) {
	r.mu.Lock()
	defer r.mu.Unlock()

	delete(r.reserved, replay.ID)
	r.standings[replay.ID] = ReplayStanding{ID: replay.ID, State: replay.State, ExpiresAt: replay.ExpiresAt}
}

// Update tells the state the Replay with id is in. It does nothing for a Replay the
// Roster does not know.
func (r *Roster) Update(id ReplayID, state ReplayState) {
	r.mu.Lock()
	defer r.mu.Unlock()

	if standing, known := r.standings[id]; known {
		standing.State = state
		r.standings[id] = standing
	}
}

// Remove forgets the Replay with id and frees its place.
func (r *Roster) Remove(id ReplayID) {
	r.mu.Lock()
	defer r.mu.Unlock()

	delete(r.reserved, id)
	delete(r.standings, id)
}

// Active returns the ids of the active Replays, in any order.
func (r *Roster) Active() []ReplayID {
	r.mu.Lock()
	defer r.mu.Unlock()

	return r.active()
}

// CountByState returns how many Replays are in each ReplayState, or nil before a
// Recall succeeded.
func (r *Roster) CountByState() map[ReplayState]int {
	r.mu.Lock()
	defer r.mu.Unlock()

	if !r.recalled {
		return nil
	}

	r.prune()

	counts := map[ReplayState]int{}
	for _, state := range ReplayStates() {
		counts[state] = 0
	}

	for _, standing := range r.standings {
		counts[standing.State]++
	}

	return counts
}

func (r *Roster) active() []ReplayID {
	r.prune()

	var active []ReplayID

	for id, standing := range r.standings {
		if standing.State.Active() {
			active = append(active, id)
		}
	}

	return active
}

func (r *Roster) prune() {
	now := r.clock.Now()

	for id, standing := range r.standings {
		if !now.Before(standing.ExpiresAt) {
			delete(r.standings, id)
		}
	}
}
