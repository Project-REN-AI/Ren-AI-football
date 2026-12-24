// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"errors"
	"fmt"
	"reflect"
	"slices"
	"strconv"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// RetryQueueOnBroker is a domain.RetryQueue, how a test reads the messages with
// one Key its broker keeps for a stage, in order, and how it stops and starts the
// broker.
type RetryQueueOnBroker struct {
	Retries domain.RetryQueue
	Sent    func(t *testing.T, stage domain.DeliveryStage, key string) []domain.FailedMatchEvent
	Stop    func(t *testing.T)
	Start   func(t *testing.T)
}

// RetryQueueContract runs the behaviour every domain.RetryQueue keeps as subtests
// of t, one after the other, against the same broker.
func RetryQueueContract(t *testing.T, on RetryQueueOnBroker) {
	t.Helper()

	for _, stage := range domain.DeliveryStages()[1:] {
		t.Run(stage.String(), func(t *testing.T) {
			failedMatchEventsContract(t, failedMatchEventsOnBroker{
				send: func(ctx context.Context, failed domain.FailedMatchEvent) error {
					return on.Retries.Send(ctx, stage, failed)
				},
				sent: func(t *testing.T, key string) []domain.FailedMatchEvent {
					t.Helper()

					return on.Sent(t, stage, key)
				},
				stop:  on.Stop,
				start: on.Start,
			})
		})
	}

	t.Run("keeps an event only for the stage it was sent to", func(t *testing.T) {
		const replay = "2e3f4a5b-6c7d-4e8f-9a0b-1c2d3e4f5a6b"

		sendEventually(t, func(ctx context.Context) error {
			return on.Retries.Send(ctx, domain.SecondRetry, failedOf(replay, "1"))
		})

		for _, stage := range domain.DeliveryStages()[1:] {
			if got := on.Sent(t, stage, replay); (len(got) > 0) != (stage == domain.SecondRetry) {
				t.Errorf("%v keeps %+v, want it only at %v", stage, got, domain.SecondRetry)
			}
		}
	})
}

// DeadLetterQueueOnBroker is a domain.DeadLetterQueue, how a test reads the
// messages with one Key its broker keeps, in order, and how it stops and starts
// the broker.
type DeadLetterQueueOnBroker struct {
	DeadLetters domain.DeadLetterQueue
	Sent        func(t *testing.T, key string) []domain.FailedMatchEvent
	Stop        func(t *testing.T)
	Start       func(t *testing.T)
}

// DeadLetterQueueContract runs the behaviour every domain.DeadLetterQueue keeps as
// subtests of t, one after the other, against the same broker, where no dead
// letter was kept before.
func DeadLetterQueueContract(t *testing.T, on DeadLetterQueueOnBroker) {
	t.Helper()

	t.Run("reads nothing before the first message ever kept", func(t *testing.T) {
		if read, err := readAll(t.Context(), on.DeadLetters); err != nil || len(read) > 0 {
			t.Errorf("Read() = %+v, %v, want nothing", read, WithCause(err))
		}
	})

	failedMatchEventsContract(t, failedMatchEventsOnBroker{send: on.DeadLetters.Send, sent: on.Sent, stop: on.Stop, start: on.Start})

	t.Run("reads every message kept, those with one Key in order, as many times as asked", func(t *testing.T) {
		const one, other = "read, one key", "read, another key \xff"

		noIndex := failedOf(one, "")
		want := map[string][]domain.FailedMatchEvent{
			one:   {failedOf(one, "2"), noIndex, failedOf(one, "1"), failedOf(one, "2")},
			other: {failedOf(other, "1"), failedOf(other, "one")},
		}

		for _, failed := range []domain.FailedMatchEvent{want[one][0], want[other][0], want[one][1], want[one][2], want[other][1], want[one][3]} {
			sendEventually(t, func(ctx context.Context) error { return on.DeadLetters.Send(ctx, failed) })
		}

		for range 2 {
			read, err := readAll(t.Context(), on.DeadLetters)
			if err != nil {
				t.Fatalf("Read() = %v", WithCause(err))
			}

			for key, wanted := range want {
				if got := withKey(read, key); !reflect.DeepEqual(got, wanted) {
					t.Errorf("read of %q = %+v, want %+v", key, got, wanted)
				}
			}
		}
	})

	t.Run("ends without waiting for the messages kept while it reads", func(t *testing.T) {
		const key = "kept during a Read"

		handed := 0
		if err := on.DeadLetters.Read(t.Context(), func(ctx context.Context, _ domain.FailedMatchEvent) error {
			handed++

			return on.DeadLetters.Send(ctx, failedOf(key, strconv.Itoa(handed)))
		}); err != nil {
			t.Fatalf("Read() = %v", WithCause(err))
		}

		read, err := readAll(t.Context(), on.DeadLetters)
		if got := withKey(read, key); err != nil || handed == 0 || len(got) != handed {
			t.Errorf("the next Read() has %d of the %d messages kept during the last one, %v", len(got), handed, WithCause(err))
		}
	})

	t.Run("stops at the error of who receives a message", func(t *testing.T) {
		handed := 0
		if err := on.DeadLetters.Read(t.Context(), func(context.Context, domain.FailedMatchEvent) error {
			handed++

			return errNotSettled
		}); !errors.Is(err, errNotSettled) || handed != 1 {
			t.Errorf("Read() = %v after %d messages, want %v after 1", err, handed, errNotSettled)
		}
	})

	t.Run("does not read while the broker is out, and reads everything once it is back", func(t *testing.T) {
		const key = "read once the broker is back"

		sendEventually(t, func(ctx context.Context) error { return on.DeadLetters.Send(ctx, failedOf(key, "1")) })
		on.Stop(t)
		expectCode(t, sendWithin(t, func(ctx context.Context) error {
			_, err := readAll(ctx, on.DeadLetters)

			return err
		}), domain.DependencyUnavailableCode)
		on.Start(t)

		Eventually(t, recoveryDeadline, func(ctx context.Context) error {
			read, err := readAll(ctx, on.DeadLetters)
			if err != nil {
				return WithCause(err)
			}

			if got := withKey(read, key); len(got) == 0 {
				return fmt.Errorf("read %d messages, none with the key %q", len(read), key)
			}

			return nil
		})
	})
}

func readAll(ctx context.Context, queue domain.DeadLetterQueue) ([]domain.FailedMatchEvent, error) {
	var read []domain.FailedMatchEvent

	err := queue.Read(ctx, func(_ context.Context, failed domain.FailedMatchEvent) error {
		read = append(read, failed)

		return nil
	})

	return read, err
}

func withKey(messages []domain.FailedMatchEvent, key string) []domain.FailedMatchEvent {
	return slices.DeleteFunc(slices.Clone(messages), func(failed domain.FailedMatchEvent) bool { return failed.Message.Key != key })
}

type failedMatchEventsOnBroker struct {
	send  func(ctx context.Context, failed domain.FailedMatchEvent) error
	sent  func(t *testing.T, key string) []domain.FailedMatchEvent
	stop  func(t *testing.T)
	start func(t *testing.T)
}

func failedMatchEventsContract(t *testing.T, on failedMatchEventsOnBroker) {
	t.Helper()

	t.Run("keeps each message as it was received, with why it failed, in the order they were sent", func(t *testing.T) {
		const key = "not the id of a Replay \xff"

		sendEventually(t, func(ctx context.Context) error { return on.send(ctx, failedOf("the first of the topic", "1")) })

		unreadable := failedOf(key, "")
		unreadable.Message.Value = []byte{0xff, 0x00, '{'}
		unreadable.Cause, unreadable.Attempts = domain.CauseOutsideSchema, 1

		want := []domain.FailedMatchEvent{failedOf(key, "2"), unreadable, failedOf(key, "one"), failedOf(key, "2")}
		for _, failed := range want {
			if err := sendWithin(t, func(ctx context.Context) error { return on.send(ctx, failed) }); err != nil {
				t.Fatalf("Send() = %v", WithCause(err))
			}
		}

		if got := on.sent(t, key); !reflect.DeepEqual(got, want) {
			t.Errorf("sent = %+v, want %+v", got, want)
		}
	})

	t.Run("is unavailable while the broker is out and keeps the message once it is back", func(t *testing.T) {
		const replay = "1d2e3f4a-5b6c-4d7e-8f9a-0b1c2d3e4f5a"

		failed := failedOf(replay, "1")
		send := func(ctx context.Context) error { return on.send(ctx, failed) }

		on.stop(t)
		expectCode(t, sendWithin(t, send), domain.DependencyUnavailableCode)
		on.start(t)

		sendEventually(t, send)

		if got := on.sent(t, replay); len(got) == 0 || !reflect.DeepEqual(got[len(got)-1], failed) {
			t.Errorf("sent = %+v, want it to end with %+v", got, failed)
		}
	})
}

func failedOf(key, index string) domain.FailedMatchEvent {
	message := domain.MatchEventMessage{Key: key, Index: index, Value: []byte(`{"index": ` + index + `}`), PublishedAt: publishedBefore(time.Now())}

	return domain.NewFailedMatchEvent(message, domain.SecondRetry, domain.CauseDependencyUnavailable, time.Now())
}

func publishedBefore(instant time.Time) time.Time {
	return instant.Add(-time.Minute).UTC().Truncate(time.Millisecond)
}

func sendWithin(t *testing.T, send func(ctx context.Context) error) error {
	t.Helper()

	ctx, cancel := context.WithTimeout(t.Context(), publishTimeout)
	defer cancel()

	return send(ctx)
}

func sendEventually(t *testing.T, send func(ctx context.Context) error) {
	t.Helper()

	Eventually(t, recoveryDeadline, func(ctx context.Context) error {
		ctx, cancel := context.WithTimeout(ctx, publishTimeout)
		defer cancel()

		return send(ctx)
	})
}
