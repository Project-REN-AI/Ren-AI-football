// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	"context"
	"errors"
	"fmt"
	"strconv"
	"sync"
	"time"
)

// ReprocessingInProgressCode is the ProblemCode of a Reprocessing asked for while
// another one runs.
const ReprocessingInProgressCode ProblemCode = "live.reprocessing-in-progress"

const reprocessingTimeout = 10 * time.Second

// Reprocessing is what became of the MatchEvents of the DeadLetterQueue. Each one
// counts once, by its Replay and its index, however many copies the queue keeps.
type Reprocessing struct {
	// Republished is how many went back to the MatchEventRepublisher.
	Republished int
	// AlreadyStored is how many the MatchEventStore already had.
	AlreadyStored int
	// Expired is how many belong to a Replay that no longer exists.
	Expired int
	// Unreadable is how many messages do not tell their Replay or their index.
	Unreadable int
}

// DeadLetters returns the MatchEvents of a DeadLetterQueue to a
// MatchEventRepublisher, one Reprocessing at a time. It is safe for concurrent use.
type DeadLetters struct {
	queue     DeadLetterQueue
	publisher MatchEventRepublisher
	replays   ReplayStore
	events    MatchEventStore
	clock     Clock
	running   sync.Mutex
}

// NewDeadLetters returns the DeadLetters of queue, whose events go back to
// publisher unless events has them or replays no longer has their Replay.
func NewDeadLetters(queue DeadLetterQueue, publisher MatchEventRepublisher, replays ReplayStore, events MatchEventStore, clock Clock) *DeadLetters {
	return &DeadLetters{queue: queue, publisher: publisher, replays: replays, events: events, clock: clock}
}

// Reprocess republishes, as they are, the messages the queue keeps when it is
// called, except those already stored, expired or unreadable, and leaves them in the
// queue. It fails with a DomainError of ReprocessingInProgressCode while another
// Reprocessing runs. When a dependency stops answering, it returns what it did so
// far with a DomainError of DependencyUnavailableCode. Asking again is harmless.
func (d *DeadLetters) Reprocess(ctx context.Context) (Reprocessing, error) {
	return d.reprocess(ctx, func(string) bool { return true })
}

// ReprocessReplay does what Reprocess does only with the messages whose Key is replay.
func (d *DeadLetters) ReprocessReplay(ctx context.Context, replay ReplayID) (Reprocessing, error) {
	return d.reprocess(ctx, func(key string) bool { return key == string(replay) })
}

func (d *DeadLetters) reprocess(ctx context.Context, inScope func(key string) bool) (Reprocessing, error) {
	if !d.running.TryLock() {
		return Reprocessing{}, NewDomainError(ReprocessingInProgressCode, "Another reprocessing of the dead letters is running.")
	}
	defer d.running.Unlock()

	run := reprocessingRun{DeadLetters: d, considered: map[eventIdentity]struct{}{}, expiries: map[ReplayID]time.Time{}}

	err := d.queue.Read(ctx, func(ctx context.Context, failed FailedMatchEvent) error {
		if !inScope(failed.Message.Key) {
			return nil
		}

		return within(ctx, reprocessingTimeout, func(ctx context.Context) error { return run.consider(ctx, failed.Message) })
	})
	if isUnavailable(err) {
		return run.done, stoppedMidway(run.done, errors.Unwrap(err))
	}

	return run.done, err
}

func stoppedMidway(done Reprocessing, cause error) *DomainError {
	return NewDomainError(DependencyUnavailableCode, fmt.Sprintf(
		"A dependency of the service does not answer, so the reprocessing stopped before the end: "+
			"%d republished, %d already stored, %d expired and %d unreadable so far. "+
			"One more event may have been republished. Running it again is harmless.",
		done.Republished, done.AlreadyStored, done.Expired, done.Unreadable)).CausedBy(cause)
}

type eventIdentity struct {
	replay ReplayID
	index  int
}

type reprocessingRun struct {
	*DeadLetters

	done       Reprocessing
	considered map[eventIdentity]struct{}
	expiries   map[ReplayID]time.Time
}

func (r *reprocessingRun) consider(ctx context.Context, message MatchEventMessage) error {
	event, readable := identityOf(message)
	if !readable {
		r.done.Unreadable++

		return nil
	}

	if _, repeated := r.considered[event]; repeated {
		return nil
	}

	r.considered[event] = struct{}{}

	expiresAt, err := r.expiryOf(ctx, event.replay)
	if err != nil {
		return err
	}

	if !r.clock.Now().Before(expiresAt) {
		r.done.Expired++

		return nil
	}

	stored, err := r.events.Contains(ctx, event.replay, event.index)
	if err != nil {
		return err
	}

	if stored {
		r.done.AlreadyStored++

		return nil
	}

	if err := r.publisher.Republish(ctx, message); err != nil {
		return err
	}

	r.done.Republished++

	return nil
}

func (r *reprocessingRun) expiryOf(ctx context.Context, id ReplayID) (time.Time, error) {
	if expiresAt, known := r.expiries[id]; known {
		return expiresAt, nil
	}

	replay, err := r.replays.Get(ctx, id)

	var refused *DomainError
	if errors.As(err, &refused) && refused.Code() == ReplayNotFoundCode {
		err = nil
	}

	if err == nil {
		r.expiries[id] = replay.ExpiresAt
	}

	return replay.ExpiresAt, err
}

func identityOf(message MatchEventMessage) (eventIdentity, bool) {
	replay, valid := ParseReplayID(message.Key)
	index, err := strconv.ParseUint(message.Index, 10, 31)

	return eventIdentity{replay: replay, index: int(index)}, valid && err == nil && index > 0
}
