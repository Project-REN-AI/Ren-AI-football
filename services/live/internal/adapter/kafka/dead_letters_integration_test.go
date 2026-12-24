// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package kafka_test

import (
	"context"
	"strconv"
	"testing"
	"time"

	"github.com/twmb/franz-go/pkg/kadm"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	keptApart    = 12
	keptBytes    = 900_000
	endOfTheRead = 25 * time.Second
)

func TestTheDeadLettersChangeWhileTheyAreRead(t *testing.T) {
	t.Parallel()

	broker := startBroker(t)
	deadLetters := newPublisher(t, broker.address).DeadLetterQueue()
	replay := replaysApart(t, 1)[0]
	value := randomBytes(t, keptBytes)

	keep := func(t *testing.T) {
		t.Helper()

		for index := range keptApart {
			message := domain.MatchEventMessage{Key: string(replay), Index: strconv.Itoa(index + 1), Value: value, PublishedAt: time.Now()}

			testsupport.Eventually(t, recoveryDeadline, func(ctx context.Context) error {
				ctx, cancel := context.WithTimeout(ctx, publishTimeout)
				defer cancel()

				return testsupport.WithCause(deadLetters.Send(ctx, domain.NewFailedMatchEvent(message, domain.FirstDelivery, domain.CauseUnexpected, time.Now())))
			})
		}
	}

	readDuring := func(t *testing.T, during func()) ([]string, error) {
		t.Helper()

		ctx, cancel := context.WithTimeout(t.Context(), endOfTheRead)
		defer cancel()

		var indexes []string

		err := deadLetters.Read(ctx, func(_ context.Context, failed domain.FailedMatchEvent) error {
			if indexes = append(indexes, failed.Message.Index); len(indexes) == 1 {
				during()
			}

			return nil
		})
		if ctx.Err() != nil {
			t.Errorf("the Read did not end by itself within %v", endOfTheRead)
		}

		return indexes, err
	}

	t.Run("the messages deleted before a Read are not in it", func(t *testing.T) {
		keep(t)
		broker.deleteRecords(t, 9)

		if indexes, err := readDuring(t, func() {}); err != nil || len(indexes) != 3 || indexes[0] != "10" {
			t.Errorf("read %v, %v, want the events 10, 11 and 12", indexes, testsupport.WithCause(err))
		}

		broker.deleteRecords(t, keptApart)

		if indexes, err := readDuring(t, func() {}); err != nil || len(indexes) != 0 {
			t.Errorf("read %v, %v, want nothing", indexes, testsupport.WithCause(err))
		}
	})

	t.Run("a Read ends when what is left of it is deleted", func(t *testing.T) {
		keep(t)

		indexes, err := readDuring(t, func() { broker.deleteRecords(t, 2*keptApart) })
		if err != nil || len(indexes) == 0 || len(indexes) >= keptApart {
			t.Errorf("read %v, %v, want only the first ones", indexes, testsupport.WithCause(err))
		}
	})

	t.Run("a Read fails when the broker stops answering midway, and the next one has everything", func(t *testing.T) {
		keep(t)

		indexes, err := readDuring(t, func() { broker.pause(t) })
		broker.unpause(t)

		if !isUnavailable(err) || len(indexes) == 0 || len(indexes) >= keptApart {
			t.Errorf("read %v, %v, want only the first ones and %s", indexes, err, domain.DependencyUnavailableCode)
		}

		testsupport.Eventually(t, recoveryDeadline, func(context.Context) error {
			indexes, err = readDuring(t, func() {})

			return testsupport.WithCause(err)
		})

		if len(indexes) != keptApart {
			t.Errorf("read %v, want the %d events", indexes, keptApart)
		}
	})

	t.Run("a Read fails when the topic is deleted midway, and the next one has nothing", func(t *testing.T) {
		indexes, err := readDuring(t, func() { broker.deleteTopic(t, kafka.DeadLettersTopic) })
		if !isUnavailable(err) || len(indexes) == 0 || len(indexes) >= keptApart {
			t.Errorf("read %v, %v, want only the first ones and %s", indexes, err, domain.DependencyUnavailableCode)
		}

		if indexes, err := readDuring(t, func() {}); err != nil || len(indexes) != 0 {
			t.Errorf("read %v, %v, want nothing", indexes, testsupport.WithCause(err))
		}
	})

	t.Run("a Read fails when the topic is deleted and created again midway", func(t *testing.T) {
		keep(t)

		indexes, err := readDuring(t, func() {
			broker.deleteTopic(t, kafka.DeadLettersTopic)
			keep(t)
		})
		if !isUnavailable(err) || len(indexes) == 0 || len(indexes) >= keptApart {
			t.Errorf("read %v, %v, want only the first ones and %s", indexes, err, domain.DependencyUnavailableCode)
		}
	})
}

func (b *broker) deleteRecords(t *testing.T, before int64) {
	t.Helper()

	ends, err := b.admin.ListEndOffsets(t.Context(), kafka.DeadLettersTopic)
	if err != nil {
		t.Fatal(err)
	}

	offsets := kadm.Offsets{}

	ends.Each(func(end kadm.ListedOffset) {
		if end.Offset > 0 {
			offsets.AddOffset(end.Topic, end.Partition, before, -1)
		}
	})

	deleted, err := b.admin.DeleteRecords(t.Context(), offsets)
	if err != nil {
		t.Fatal(err)
	}

	if err := deleted.Error(); err != nil {
		t.Fatal(err)
	}
}
