// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport_test

import (
	"slices"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestFakeClock(t *testing.T) {
	t.Parallel()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.FixedZone("BRT", -3*60*60)))
	testsupport.ClockContract(t, clock, clock.Advance)

	before := clock.Now()
	clock.Advance(time.Minute)

	if got := clock.Now().Sub(before); got != time.Minute {
		t.Errorf("the clock moved %v, want %v", got, time.Minute)
	}
}

func TestFakeReplayIDGenerator(t *testing.T) {
	t.Parallel()

	testsupport.ReplayIDGeneratorContract(t, &testsupport.FakeReplayIDGenerator{})
}

func TestFakeReplayStore(t *testing.T) {
	t.Parallel()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	store := testsupport.NewFakeReplayStore(clock)

	testsupport.ReplayStoreContract(t, testsupport.ReplayStoreOnClock{
		Store:     store,
		Clock:     clock,
		WaitUntil: func(_ *testing.T, instant time.Time) { clock.Advance(instant.Sub(clock.Now())) },
		Stop:      func(*testing.T) { store.Stop() },
		Start:     func(*testing.T) { store.Start() },
	})
}

func TestFakeMatchEventStore(t *testing.T) {
	t.Parallel()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	store := testsupport.NewFakeMatchEventStore(clock)

	testsupport.MatchEventStoreContract(t, &testsupport.FakeReplayIDGenerator{}, testsupport.MatchEventStoreOnClock{
		Store:     store,
		Clock:     clock,
		WaitUntil: func(_ *testing.T, instant time.Time) { clock.Advance(instant.Sub(clock.Now())) },
		Stop:      func(*testing.T) { store.Stop() },
		Start:     func(*testing.T) { store.Start() },
	})
}

func TestFakeMatchSource(t *testing.T) {
	t.Parallel()

	source := testsupport.NewFakeMatchSource()

	testsupport.MatchSourceContract(t, source, source)
}

func TestFakeMatchResultSource(t *testing.T) {
	t.Parallel()

	source := testsupport.NewFakeMatchResultSource()

	testsupport.MatchResultSourceContract(t, source, source)
}

func TestFakeMatchEventPublisher(t *testing.T) {
	t.Parallel()

	publisher := testsupport.NewFakeMatchEventPublisher(testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC)))

	testsupport.MatchEventPublisherContract(t, testsupport.PublisherOnBroker{
		Publisher: publisher,
		Published: func(_ *testing.T, replay domain.ReplayID) []domain.MatchEvent {
			var events []domain.MatchEvent
			for _, published := range publisher.Publications(replay) {
				events = append(events, published.Event)
			}

			return events
		},
		Stop:  func(*testing.T) { publisher.Stop() },
		Start: func(*testing.T) { publisher.Start() },
	})
}

func TestFakeMatchEventRepublisher(t *testing.T) {
	t.Parallel()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	publisher := testsupport.NewFakeMatchEventPublisher(clock)

	testsupport.MatchEventRepublisherContract(t, testsupport.RepublisherOnBroker{
		Republisher: publisher,
		Clock:       clock,
		Messages: func(_ *testing.T, key string) []domain.MatchEventMessage {
			return slices.DeleteFunc(publisher.Messages(), func(message domain.MatchEventMessage) bool { return message.Key != key })
		},
		Stop:  func(*testing.T) { publisher.Stop() },
		Start: func(*testing.T) { publisher.Start() },
	})
}

func TestFakeMatchEventSubscription(t *testing.T) {
	t.Parallel()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	publisher := testsupport.NewFakeMatchEventPublisher(clock)
	retries := testsupport.NewFakeRetryQueue()

	testsupport.MatchEventSubscriptionContract(t, testsupport.SubscriptionOnBroker{
		Subscription:   testsupport.NewFakeMatchEventSubscription(publisher, retries),
		Clock:          clock,
		Publisher:      publisher,
		Retries:        retries,
		PublishMessage: publisher.Republish,
		Stop: func(*testing.T) {
			publisher.Stop()
			retries.Stop()
		},
		Start: func(*testing.T) {
			publisher.Start()
			retries.Start()
		},
	})
}

func TestFakeRetryQueue(t *testing.T) {
	t.Parallel()

	retries := testsupport.NewFakeRetryQueue()

	testsupport.RetryQueueContract(t, testsupport.RetryQueueOnBroker{
		Retries: retries,
		Sent: func(_ *testing.T, stage domain.DeliveryStage, key string) []domain.FailedMatchEvent {
			return withKey(retries.Sent(stage), key)
		},
		Stop:  func(*testing.T) { retries.Stop() },
		Start: func(*testing.T) { retries.Start() },
	})
}

func TestFakeDeadLetterQueue(t *testing.T) {
	t.Parallel()

	deadLetters := testsupport.NewFakeDeadLetterQueue()

	testsupport.DeadLetterQueueContract(t, testsupport.DeadLetterQueueOnBroker{
		DeadLetters: deadLetters,
		Sent: func(_ *testing.T, key string) []domain.FailedMatchEvent {
			return withKey(deadLetters.Sent(), key)
		},
		Stop:  func(*testing.T) { deadLetters.Stop() },
		Start: func(*testing.T) { deadLetters.Start() },
	})
}

func withKey(sent []domain.FailedMatchEvent, key string) []domain.FailedMatchEvent {
	return slices.DeleteFunc(sent, func(failed domain.FailedMatchEvent) bool { return failed.Message.Key != key })
}
