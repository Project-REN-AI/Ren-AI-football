// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"reflect"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const publishTimeout = 5 * time.Second

// PublisherOnBroker is a domain.MatchEventPublisher, how a test reads the events
// of a Replay its broker keeps, in order, and how it stops and starts the broker.
type PublisherOnBroker struct {
	Publisher domain.MatchEventPublisher
	Published func(t *testing.T, replay domain.ReplayID) []domain.MatchEvent
	Stop      func(t *testing.T)
	Start     func(t *testing.T)
}

// MatchEventPublisherContract runs the behaviour every domain.MatchEventPublisher
// keeps as subtests of t, one after the other, against the same broker.
func MatchEventPublisherContract(t *testing.T, on PublisherOnBroker) {
	t.Helper()

	ids := &FakeReplayIDGenerator{}
	event := func(replay domain.ReplayID, index int) domain.MatchEvent {
		return domain.MatchEvent{
			Replay: replay, Index: index, TotalEvents: 9, Period: 1, PeriodTime: domain.PeriodTime(index), Type: domain.EventPass, Team: domain.SideAway,
			Player: &domain.Player{Name: "Ana Alves"}, Location: &domain.Location{X: 60.5, Y: 40},
			Pass: &domain.Pass{Length: 12.5, Angle: -1.25, Height: domain.PassHeightGround},
		}
	}
	publish := func(t *testing.T, published domain.MatchEvent) error {
		t.Helper()

		ctx, cancel := context.WithTimeout(t.Context(), publishTimeout)
		defer cancel()

		return on.Publisher.Publish(ctx, published)
	}

	t.Run("keeps the events of each Replay in the order they were published, repetitions included", func(t *testing.T) {
		one, other := ids.NewReplayID(), ids.NewReplayID()

		for _, published := range []domain.MatchEvent{event(one, 1), event(other, 1), event(one, 2), event(one, 2), event(other, 2), event(one, 3)} {
			if err := publish(t, published); err != nil {
				t.Fatalf("Publish() = %v", err)
			}
		}

		for replay, want := range map[domain.ReplayID][]domain.MatchEvent{
			one:   {event(one, 1), event(one, 2), event(one, 2), event(one, 3)},
			other: {event(other, 1), event(other, 2)},
		} {
			if got := on.Published(t, replay); !reflect.DeepEqual(got, want) {
				t.Errorf("published of %s = %+v, want %+v", replay, got, want)
			}
		}
	})

	t.Run("is unavailable while the broker is out and publishes once it is back", func(t *testing.T) {
		replay := ids.NewReplayID()

		on.Stop(t)
		expectCode(t, publish(t, event(replay, 1)), domain.DependencyUnavailableCode)
		on.Start(t)

		Eventually(t, recoveryDeadline, func(ctx context.Context) error {
			ctx, cancel := context.WithTimeout(ctx, publishTimeout)
			defer cancel()

			return on.Publisher.Publish(ctx, event(replay, 1))
		})

		if err := publish(t, event(replay, 2)); err != nil {
			t.Fatalf("Publish() = %v", err)
		}

		if got := on.Published(t, replay); len(got) < 2 || !reflect.DeepEqual(got[len(got)-2:], []domain.MatchEvent{event(replay, 1), event(replay, 2)}) {
			t.Errorf("published = %+v, want it to end with the events 1 and 2", got)
		}
	})
}

// RepublisherOnBroker is a domain.MatchEventRepublisher, the clock of its broker,
// how a test reads the messages with one Key the broker keeps where the events go,
// in order, and how it stops and starts the broker.
type RepublisherOnBroker struct {
	Republisher domain.MatchEventRepublisher
	Clock       domain.Clock
	Messages    func(t *testing.T, key string) []domain.MatchEventMessage
	Stop        func(t *testing.T)
	Start       func(t *testing.T)
}

// MatchEventRepublisherContract runs what a domain.MatchEventRepublisher adds to a
// domain.MatchEventPublisher as subtests of t, one after the other, against the
// same broker.
func MatchEventRepublisherContract(t *testing.T, on RepublisherOnBroker) {
	t.Helper()

	const key = "republished, not the id of a Replay \xff"

	republish := func(ctx context.Context, message domain.MatchEventMessage) error {
		ctx, cancel := context.WithTimeout(ctx, publishTimeout)
		defer cancel()

		return on.Republisher.Republish(ctx, message)
	}

	t.Run("republishes each message as it is, in order and dated now", func(t *testing.T) {
		long := on.Clock.Now().Add(-time.Hour)
		want := []domain.MatchEventMessage{
			{Key: key, Index: "2", Value: []byte("{}"), PublishedAt: long},
			{Key: key, Value: []byte{0xff, 0x00, '{'}},
			{Key: key, Index: "one", Value: []byte("{}"), PublishedAt: long},
			{Key: key, Index: "2", Value: []byte("{}"), PublishedAt: long},
		}

		earliest := on.Clock.Now().Truncate(time.Millisecond)

		for _, message := range want {
			if err := republish(t.Context(), message); err != nil {
				t.Fatalf("Republish() = %v", WithCause(err))
			}
		}

		latest := on.Clock.Now()

		got := on.Messages(t, key)
		for position := range got {
			if at := got[position].PublishedAt; at.Before(earliest) || at.After(latest) {
				t.Errorf("message %d is dated %v, want from %v to %v", position, at, earliest, latest)
			}

			got[position].PublishedAt = time.Time{}
		}

		for position := range want {
			want[position].PublishedAt = time.Time{}
		}

		if !reflect.DeepEqual(got, want) {
			t.Errorf("republished = %+v, want %+v", got, want)
		}
	})

	t.Run("does not republish while the broker is out, and does once it is back", func(t *testing.T) {
		message := domain.MatchEventMessage{Key: "republished once the broker is back", Index: "1", Value: []byte("{}")}

		on.Stop(t)
		expectCode(t, republish(t.Context(), message), domain.DependencyUnavailableCode)
		on.Start(t)

		Eventually(t, recoveryDeadline, func(ctx context.Context) error { return republish(ctx, message) })

		if got := on.Messages(t, message.Key); len(got) == 0 {
			t.Error("the broker keeps no message, want the one republished")
		}
	})
}
