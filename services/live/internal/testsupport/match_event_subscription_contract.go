// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"fmt"
	"slices"
	"sync"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	receiveDeadline = 30 * time.Second
	endDeadline     = 5 * time.Second
)

var errNotSettled = errors.New("the test does not settle the event")

// SubscriptionOnBroker is a domain.MatchEventSubscription, the clock and the
// publisher of the same broker, how a test stops and starts that broker and publishes, where the
// events of a Replay go, a message that is no MatchEvent, and a new Replay that
// such a message of another does not hold.
type SubscriptionOnBroker struct {
	Subscription     domain.MatchEventSubscription
	Clock            domain.Clock
	Publisher        domain.MatchEventPublisher
	PublishMalformed func(t *testing.T, replay domain.ReplayID)
	ReplayApartFrom  func(t *testing.T, replay domain.ReplayID) domain.ReplayID
	Stop             func(t *testing.T)
	Start            func(t *testing.T)
}

// MatchEventSubscriptionContract runs the behaviour every
// domain.MatchEventSubscription keeps as subtests of t, one after the other,
// against the same broker, where nothing was published before.
func MatchEventSubscriptionContract(t *testing.T, on SubscriptionOnBroker) {
	t.Helper()

	ids := &FakeReplayIDGenerator{}

	t.Run("waits for the first event ever published", func(t *testing.T) {
		replay := ids.NewReplayID()
		receiving := receive(t, on.Subscription, nil)

		on.publish(t, passEvent(replay, 1))
		receiving.await(t, replay, 1)
		receiving.end(t)
	})

	t.Run("tells when each event was published", func(t *testing.T) {
		replay := ids.NewReplayID()
		earliest := on.Clock.Now().Truncate(time.Millisecond)
		on.publish(t, passEvent(replay, 1))
		latest := on.Clock.Now()

		receiving := receive(t, on.Subscription, nil)
		receiving.await(t, replay, 1)
		receiving.end(t)

		if at := receiving.publishedAt[len(receiving.publishedAt)-1]; at.Before(earliest) || at.After(latest) || at.Location() != time.UTC {
			t.Errorf("published at %v, want an instant in UTC from %v to %v", at, earliest, latest)
		}
	})

	t.Run("delivers the events of each Replay in order, repetitions included", func(t *testing.T) {
		one, other := ids.NewReplayID(), ids.NewReplayID()
		receiving := receive(t, on.Subscription, nil)

		on.publish(t, passEvent(one, 1), passEvent(other, 1), passEvent(one, 2), passEvent(one, 1), passEvent(other, 2), passEvent(one, 3))
		receiving.await(t, one, 1, 2, 1, 3)
		receiving.await(t, other, 1, 2)
		receiving.end(t)
	})

	t.Run("delivers again an event that was not settled, and what came after it, and nothing settled", func(t *testing.T) {
		replay := ids.NewReplayID()
		on.publish(t, passEvent(replay, 1), passEvent(replay, 2), passEvent(replay, 3))

		interrupted := receive(t, on.Subscription, func(event domain.MatchEvent) bool { return event.Index == 2 })
		interrupted.await(t, replay, 1, 2)
		interrupted.end(t)

		again := receive(t, on.Subscription, nil)
		again.await(t, replay, 2, 3)
		again.end(t)

		on.publish(t, passEvent(replay, 4))

		last := receive(t, on.Subscription, nil)
		last.await(t, replay, 4)
		last.end(t)
	})

	t.Run("goes on once a broker that was out is back", func(t *testing.T) {
		replay := ids.NewReplayID()
		receiving := receive(t, on.Subscription, nil)

		on.publish(t, passEvent(replay, 1))
		receiving.await(t, replay, 1)
		on.Stop(t)
		on.Start(t)
		on.publish(t, passEvent(replay, 2))
		receiving.await(t, replay, 1, 2)
		receiving.end(t)
	})

	t.Run("ends in time while the broker is out, and delivers the rest once it is back", func(t *testing.T) {
		replay := ids.NewReplayID()
		interrupted := receive(t, on.Subscription, nil)

		on.publish(t, passEvent(replay, 1))
		interrupted.await(t, replay, 1)
		on.Stop(t)
		interrupted.end(t)
		on.Start(t)
		on.publish(t, passEvent(replay, 2))

		again := receive(t, on.Subscription, nil)
		again.awaitLast(t, replay, 2)
		again.end(t)
	})

	t.Run("holds only its Replay for a message that is no MatchEvent, and never settles it", func(t *testing.T) {
		held := ids.NewReplayID()
		apart := on.ReplayApartFrom(t, held)
		receiving := receive(t, on.Subscription, nil)

		on.publish(t, passEvent(held, 1))
		on.PublishMalformed(t, held)
		on.publish(t, passEvent(held, 2), passEvent(apart, 1), passEvent(apart, 2))
		receiving.await(t, held, 1)
		receiving.await(t, apart, 1, 2)
		receiving.end(t)

		again := receive(t, on.Subscription, nil)

		on.publish(t, passEvent(apart, 3))
		again.await(t, apart, 3)
		again.await(t, held)
		again.end(t)
	})
}

func (on SubscriptionOnBroker) publish(t *testing.T, events ...domain.MatchEvent) {
	t.Helper()

	for _, event := range events {
		Eventually(t, recoveryDeadline, func(ctx context.Context) error {
			ctx, cancel := context.WithTimeout(ctx, publishTimeout)
			defer cancel()

			return on.Publisher.Publish(ctx, event)
		})
	}
}

type receiving struct {
	stop  context.CancelFunc
	ended chan struct{}
	err   error

	mu       sync.Mutex
	received map[domain.ReplayID][]int

	publishedAt []time.Time
}

func receive(t *testing.T, subscription domain.MatchEventSubscription, refuses func(domain.MatchEvent) bool) *receiving {
	t.Helper()

	ctx, stop := context.WithCancel(t.Context())
	r := &receiving{stop: stop, ended: make(chan struct{}), received: map[domain.ReplayID][]int{}}

	go func() {
		defer close(r.ended)

		r.err = subscription.Receive(ctx, func(ctx context.Context, published domain.Publication) error {
			event := published.Event

			r.mu.Lock()
			r.received[event.Replay] = append(r.received[event.Replay], event.Index)
			r.publishedAt = append(r.publishedAt, published.At)
			r.mu.Unlock()

			if refuses != nil && refuses(event) {
				<-ctx.Done()

				return errNotSettled
			}

			return nil
		})
	}()

	return r
}

func (r *receiving) await(t *testing.T, replay domain.ReplayID, want ...int) {
	t.Helper()

	Eventually(t, receiveDeadline, func(context.Context) error {
		select {
		case <-r.ended:
			t.Fatalf("Receive() = %v before it was stopped", r.err)
		default:
		}

		r.mu.Lock()
		defer r.mu.Unlock()

		if got := r.received[replay]; !slices.Equal(got, want) {
			return fmt.Errorf("received the indexes %v, want %v", got, want)
		}

		return nil
	})
}

func (r *receiving) awaitLast(t *testing.T, replay domain.ReplayID, want int) {
	t.Helper()

	Eventually(t, receiveDeadline, func(context.Context) error {
		r.mu.Lock()
		defer r.mu.Unlock()

		if got := r.received[replay]; len(got) == 0 || got[len(got)-1] != want {
			return fmt.Errorf("received the indexes %v, want %d at the end", got, want)
		}

		return nil
	})
}

func (r *receiving) end(t *testing.T) {
	t.Helper()

	r.stop()

	select {
	case <-r.ended:
		if r.err == nil {
			t.Error("Receive() = nil, want the error that ended it")
		}
	case <-time.After(endDeadline):
		t.Fatalf("Receive() did not return within %v of the end of its context", endDeadline)
	}
}
