// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"fmt"
	"reflect"
	"slices"
	"sync"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	receiveDeadline = 30 * time.Second
	endDeadline     = 5 * time.Second

	noMatchEvent = -1
)

var errNotSettled = errors.New("the test does not settle the message")

// SubscriptionOnBroker is a domain.MatchEventSubscription, the clock, the publisher
// and the retry queue of the same broker, and how a test stops and starts that broker and
// publishes there, where the events go, any message.
type SubscriptionOnBroker struct {
	Subscription   domain.MatchEventSubscription
	Clock          domain.Clock
	Publisher      domain.MatchEventPublisher
	Retries        domain.RetryQueue
	PublishMessage func(ctx context.Context, message domain.MatchEventMessage) error
	Stop           func(t *testing.T)
	Start          func(t *testing.T)
}

// MatchEventSubscriptionContract runs the behaviour every
// domain.MatchEventSubscription keeps as subtests of t, one after the other,
// against the same broker, where nothing was published before.
func MatchEventSubscriptionContract(t *testing.T, on SubscriptionOnBroker) {
	t.Helper()

	ids := &FakeReplayIDGenerator{}

	t.Run("waits for the first event ever published", func(t *testing.T) {
		replay := ids.NewReplayID()
		receiving := receive(t, on.Subscription, domain.FirstDelivery, nil)

		on.publish(t, passEvent(replay, 1))
		receiving.await(t, replay, 1)
		receiving.end(t)
	})

	t.Run("tells when each event was published", func(t *testing.T) {
		replay := ids.NewReplayID()
		earliest := on.Clock.Now().Truncate(time.Millisecond)
		on.publish(t, passEvent(replay, 1))
		latest := on.Clock.Now()

		receiving := receive(t, on.Subscription, domain.FirstDelivery, nil)
		receiving.await(t, replay, 1)
		receiving.end(t)

		if at := receiving.deliveries(replay)[0].Message.PublishedAt; at.Before(earliest) || at.After(latest) || at.Location() != time.UTC {
			t.Errorf("published at %v, want an instant in UTC from %v to %v", at, earliest, latest)
		}
	})

	t.Run("delivers the events of each Replay in order, repetitions included", func(t *testing.T) {
		one, other := ids.NewReplayID(), ids.NewReplayID()
		receiving := receive(t, on.Subscription, domain.FirstDelivery, nil)

		on.publish(t, passEvent(one, 1), passEvent(other, 1), passEvent(one, 2), passEvent(one, 1), passEvent(other, 2), passEvent(one, 3))
		receiving.await(t, one, 1, 2, 1, 3)
		receiving.await(t, other, 1, 2)
		receiving.end(t)
	})

	t.Run("goes on once a broker that was out is back", func(t *testing.T) {
		replay := ids.NewReplayID()
		receiving := receive(t, on.Subscription, domain.FirstDelivery, nil)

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
		interrupted := receive(t, on.Subscription, domain.FirstDelivery, nil)

		on.publish(t, passEvent(replay, 1))
		interrupted.await(t, replay, 1)
		on.Stop(t)
		interrupted.end(t)
		on.Start(t)
		on.publish(t, passEvent(replay, 2))

		again := receive(t, on.Subscription, domain.FirstDelivery, nil)
		again.awaitLast(t, replay, 2)
		again.end(t)
	})

	t.Run("hands over a message that is no MatchEvent as it is, and once settled the later ones", func(t *testing.T) {
		replay := ids.NewReplayID()
		malformed := domain.MatchEventMessage{Key: string(replay), Index: "two", Value: []byte{0xff, '{'}}
		receiving := receive(t, on.Subscription, domain.FirstDelivery, nil)

		on.publish(t, passEvent(replay, 1))
		sendEventually(t, func(ctx context.Context) error { return on.PublishMessage(ctx, malformed) })
		on.publish(t, passEvent(replay, 3))
		receiving.await(t, replay, 1, noMatchEvent, 3)
		receiving.end(t)

		got := receiving.deliveries(replay)[1]
		malformed.PublishedAt = got.Message.PublishedAt

		if want := (domain.Delivery{Message: malformed}); !reflect.DeepEqual(got, want) {
			t.Errorf("received %+v, want %+v", got, want)
		}
	})

	for _, stage := range domain.DeliveryStages() {
		t.Run("returns the error of settle at "+stage.String()+", and delivers the message again, before the later ones, and nothing settled", func(t *testing.T) {
			replay := ids.NewReplayID()
			on.keep(t, stage, passEvent(replay, 1), passEvent(replay, 2), passEvent(replay, 3))

			refusing := receive(t, on.Subscription, stage, func(_ context.Context, delivery domain.Delivery) error {
				if delivery.Event.Replay == replay && delivery.Event.Index == 2 {
					return errNotSettled
				}

				return nil
			})
			if err := refusing.awaitEnd(t); !errors.Is(err, errNotSettled) {
				t.Errorf("Receive() = %v, want %v", err, errNotSettled)
			}

			refusing.await(t, replay, 1, 2)

			again := receive(t, on.Subscription, stage, nil)
			again.await(t, replay, 2, 3)
			again.end(t)

			on.keep(t, stage, passEvent(replay, 4))

			last := receive(t, on.Subscription, stage, nil)
			last.await(t, replay, 4)
			last.end(t)
		})
	}

	for _, stage := range domain.DeliveryStages()[1:] {
		t.Run("delivers at "+stage.String()+" the message as it was, with when it was first published and when it failed", func(t *testing.T) {
			replay := ids.NewReplayID()
			event := passEvent(replay, 1)
			wellFormed, malformed := failedAt(t, event, time.Now()), failedAt(t, event, time.Now().Add(time.Millisecond))
			malformed.Message.Value = []byte("{")

			receiving := receive(t, on.Subscription, stage, nil)

			for _, failed := range []domain.FailedMatchEvent{wellFormed, malformed} {
				sendEventually(t, func(ctx context.Context) error { return on.Retries.Send(ctx, stage, failed) })
			}

			receiving.await(t, replay, 1, noMatchEvent)
			receiving.end(t)

			want := []domain.Delivery{
				{Message: wellFormed.Message, Event: &event, FailedAt: wellFormed.FailedAt},
				{Message: malformed.Message, FailedAt: malformed.FailedAt},
			}
			if got := receiving.deliveries(replay); !reflect.DeepEqual(got, want) {
				t.Errorf("received %+v, want %+v", got, want)
			}
		})
	}

	t.Run("delivers at every other stage while one is stuck", func(t *testing.T) {
		stuckReplay, replay := ids.NewReplayID(), ids.NewReplayID()
		stuck := receive(t, on.Subscription, domain.LastRetry, func(ctx context.Context, _ domain.Delivery) error {
			<-ctx.Done()

			return ctx.Err()
		})

		on.keep(t, domain.LastRetry, passEvent(stuckReplay, 1))
		stuck.await(t, stuckReplay, 1)

		for _, stage := range []domain.DeliveryStage{domain.FirstDelivery, domain.FirstRetry, domain.SecondRetry} {
			receiving := receive(t, on.Subscription, stage, nil)

			on.keep(t, stage, passEvent(replay, 1))
			receiving.await(t, replay, 1)
			receiving.end(t)
		}

		stuck.end(t)
	})
}

func (on SubscriptionOnBroker) publish(t *testing.T, events ...domain.MatchEvent) {
	t.Helper()

	on.keep(t, domain.FirstDelivery, events...)
}

func (on SubscriptionOnBroker) keep(t *testing.T, stage domain.DeliveryStage, events ...domain.MatchEvent) {
	t.Helper()

	for _, event := range events {
		sendEventually(t, func(ctx context.Context) error {
			if stage == domain.FirstDelivery {
				return on.Publisher.Publish(ctx, event)
			}

			return on.Retries.Send(ctx, stage, failedAt(t, event, time.Now()))
		})
	}
}

func failedAt(t *testing.T, event domain.MatchEvent, instant time.Time) domain.FailedMatchEvent {
	t.Helper()

	message, err := messageOf(event)
	if err != nil {
		t.Fatal(err)
	}

	message.PublishedAt = publishedBefore(instant)

	return domain.NewFailedMatchEvent(message, domain.FirstDelivery, domain.CauseDependencyUnavailable, instant)
}

type receiving struct {
	stop  context.CancelFunc
	ended chan struct{}
	err   error

	mu       sync.Mutex
	received map[domain.ReplayID][]domain.Delivery
}

func receive(t *testing.T, subscription domain.MatchEventSubscription, stage domain.DeliveryStage, settle func(ctx context.Context, delivery domain.Delivery) error) *receiving {
	t.Helper()

	ctx, stop := context.WithCancel(t.Context())
	r := &receiving{stop: stop, ended: make(chan struct{}), received: map[domain.ReplayID][]domain.Delivery{}}

	go func() {
		defer close(r.ended)

		r.err = subscription.Receive(ctx, stage, func(ctx context.Context, delivery domain.Delivery) error {
			replay := domain.ReplayID(delivery.Message.Key)

			r.mu.Lock()
			r.received[replay] = append(r.received[replay], delivery)
			r.mu.Unlock()

			if settle == nil {
				return nil
			}

			return settle(ctx, delivery)
		})
	}()

	return r
}

func (r *receiving) deliveries(replay domain.ReplayID) []domain.Delivery {
	r.mu.Lock()
	defer r.mu.Unlock()

	return slices.Clone(r.received[replay])
}

func (r *receiving) indexes(replay domain.ReplayID) []int {
	var indexes []int

	for _, delivery := range r.deliveries(replay) {
		if delivery.Event == nil {
			indexes = append(indexes, noMatchEvent)
		} else {
			indexes = append(indexes, delivery.Event.Index)
		}
	}

	return indexes
}

func (r *receiving) await(t *testing.T, replay domain.ReplayID, want ...int) {
	t.Helper()

	Eventually(t, receiveDeadline, func(context.Context) error {
		if got := r.indexes(replay); !slices.Equal(got, want) {
			return fmt.Errorf("received the indexes %v, want %v", got, want)
		}

		return nil
	})
}

func (r *receiving) awaitLast(t *testing.T, replay domain.ReplayID, want int) {
	t.Helper()

	Eventually(t, receiveDeadline, func(context.Context) error {
		if got := r.indexes(replay); len(got) == 0 || got[len(got)-1] != want {
			return fmt.Errorf("received the indexes %v, want %d at the end", got, want)
		}

		return nil
	})
}

func (r *receiving) awaitEnd(t *testing.T) error {
	t.Helper()

	select {
	case <-r.ended:
		return r.err
	case <-time.After(receiveDeadline):
		t.Fatalf("Receive() did not return within %v", receiveDeadline)

		return nil
	}
}

func (r *receiving) end(t *testing.T) {
	t.Helper()

	select {
	case <-r.ended:
		t.Fatalf("Receive() = %v before it was stopped", r.err)
	default:
	}

	r.stop()

	select {
	case <-r.ended:
		if !errors.Is(r.err, context.Canceled) {
			t.Errorf("Receive() = %v, want %v", r.err, context.Canceled)
		}
	case <-time.After(endDeadline):
		t.Fatalf("Receive() did not return within %v of the end of its context", endDeadline)
	}
}
