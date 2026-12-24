// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka_test

import (
	"bytes"
	"context"
	"errors"
	"log/slog"
	"net"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

var errNotLogged = errors.New("no warning of the client in the log")

func TestNewPublisherRefusesAnEmptyListOfServers(t *testing.T) {
	t.Parallel()

	publisher, err := kafka.NewPublisher()
	if err == nil {
		publisher.Close()
		t.Fatal("NewPublisher() returned no error")
	}
}

func TestNewPublisherRefusesAServerThatIsNoAddress(t *testing.T) {
	t.Parallel()

	publisher, err := kafka.NewPublisher("localhost:port")
	if err == nil {
		publisher.Close()
		t.Fatal("NewPublisher() returned no error")
	}
}

func TestPublishOfAnEventThatDoesNotEncodeIsNoFailureOfTheBroker(t *testing.T) {
	t.Parallel()

	err := newPublisher(t, unusedAddress(t)).Publish(t.Context(), unencodableEvent())
	if err == nil || isUnavailable(err) {
		t.Errorf("Publish() = %v, want an error that is not %s", err, domain.DependencyUnavailableCode)
	}
}

func TestPublishAndSendReturnAtTheDeadlineWhenNothingListensAtTheServer(t *testing.T) {
	t.Parallel()

	publisher := newPublisher(t, unusedAddress(t))
	failed := domain.FailedMatchEvent{Cause: domain.CauseOutsideSchema, Attempts: 1, FailedAt: time.Now()}

	for name, send := range map[string]func(ctx context.Context) error{
		"Publish": func(ctx context.Context) error {
			return publisher.Publish(ctx, domain.MatchEvent{Replay: replayID, Index: 1})
		},
		"Send to a retry": func(ctx context.Context) error {
			return publisher.RetryQueue().Send(ctx, domain.FirstRetry, failed)
		},
		"Send to the dead letters": func(ctx context.Context) error { return publisher.DeadLetterQueue().Send(ctx, failed) },
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			expectUnavailableAtTheDeadline(t, send)
		})
	}
}

func TestConcurrentPublishesReturnAtTheDeadlineWhenTheServerAcceptsButNeverAnswers(t *testing.T) {
	t.Parallel()

	listener, err := new(net.ListenConfig).Listen(t.Context(), "tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen: %v", err)
	}

	t.Cleanup(func() { _ = listener.Close() })

	publisher := newPublisher(t, listener.Addr().String())

	var waiting sync.WaitGroup
	for range 3 {
		waiting.Go(func() { expectUnavailableAtTheDeadline(t, publishing(publisher)) })
	}

	waiting.Wait()
}

func TestPublishFailsOnceClosed(t *testing.T) {
	t.Parallel()

	publisher := newPublisher(t, unusedAddress(t))
	publisher.Close()

	if err := publisher.Publish(t.Context(), domain.MatchEvent{Replay: replayID, Index: 1}); !isUnavailable(err) {
		t.Errorf("Publish() = %v on a closed publisher, want %s", err, domain.DependencyUnavailableCode)
	}
}

func TestWarningsOfTheClientGoToTheDefaultLoggerOfTheMoment(t *testing.T) {
	publisher := newPublisher(t, unusedAddress(t))

	logged := &syncBuffer{}
	previous := slog.Default()

	slog.SetDefault(slog.New(slog.NewTextHandler(logged, nil)))
	t.Cleanup(func() { slog.SetDefault(previous) })

	expectUnavailableAtTheDeadline(t, publishing(publisher))

	testsupport.Eventually(t, time.Second, func(context.Context) error {
		if !strings.Contains(logged.String(), "level=WARN") {
			return errNotLogged
		}

		return nil
	})
}

type syncBuffer struct {
	mu     sync.Mutex
	buffer bytes.Buffer
}

func (b *syncBuffer) Write(content []byte) (int, error) {
	b.mu.Lock()
	defer b.mu.Unlock()

	return b.buffer.Write(content)
}

func (b *syncBuffer) String() string {
	b.mu.Lock()
	defer b.mu.Unlock()

	return b.buffer.String()
}

func publishing(publisher *kafka.Publisher) func(ctx context.Context) error {
	return func(ctx context.Context) error {
		return publisher.Publish(ctx, domain.MatchEvent{Replay: replayID, Index: 1})
	}
}

func expectUnavailableAtTheDeadline(t *testing.T, send func(ctx context.Context) error) {
	t.Helper()

	const (
		deadline = 200 * time.Millisecond
		overrun  = time.Second
	)

	ctx, cancel := context.WithTimeout(t.Context(), deadline)
	defer cancel()

	started := time.Now()

	if err := send(ctx); !isUnavailable(err) {
		t.Errorf("error = %v, want %s", err, domain.DependencyUnavailableCode)
	}

	if took := time.Since(started); took > deadline+overrun {
		t.Errorf("it took %v with a deadline of %v", took, deadline)
	}
}

func isUnavailable(err error) bool {
	domainErr, ok := errors.AsType[*domain.DomainError](err)

	return ok && domainErr.Code() == domain.DependencyUnavailableCode
}

func newPublisher(t *testing.T, servers ...string) *kafka.Publisher {
	t.Helper()

	publisher, err := kafka.NewPublisher(servers...)
	if err != nil {
		t.Fatalf("NewPublisher(%q): %v", servers, err)
	}

	t.Cleanup(publisher.Close)

	return publisher
}

func unusedAddress(t *testing.T) string {
	t.Helper()

	listener, err := new(net.ListenConfig).Listen(t.Context(), "tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen: %v", err)
	}

	address := listener.Addr().String()
	if err := listener.Close(); err != nil {
		t.Fatalf("close listener: %v", err)
	}

	return address
}
