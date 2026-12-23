// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package cassandra_test

import (
	"context"
	"errors"
	"net"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/cassandra"
)

func TestNewSessionRefusesAnEmptyListOfHosts(t *testing.T) {
	t.Parallel()

	session, err := cassandra.NewSession()
	if err == nil {
		session.Close()
		t.Fatal("NewSession() returned no error")
	}
}

func TestCheckFailsWhenNothingListensAtTheHost(t *testing.T) {
	t.Parallel()

	session := newSession(t, unusedAddress(t))

	if err := session.Check(t.Context()); err == nil {
		t.Error("Check() = nil with nothing listening, want an error")
	}
}

func TestCheckReturnsAtTheDeadlineWhenTheHostAcceptsButNeverAnswers(t *testing.T) {
	t.Parallel()

	listener, err := new(net.ListenConfig).Listen(t.Context(), "tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen: %v", err)
	}

	t.Cleanup(func() { _ = listener.Close() })

	session := newSession(t, listener.Addr().String())

	for range 2 {
		ctx, cancel := context.WithTimeout(t.Context(), 100*time.Millisecond)

		if err := session.Check(ctx); !errors.Is(err, context.DeadlineExceeded) {
			t.Errorf("Check() = %v, want %v", err, context.DeadlineExceeded)
		}

		cancel()
	}
}

func TestCheckFailsOnceClosed(t *testing.T) {
	t.Parallel()

	session := newSession(t, unusedAddress(t))
	session.Close()

	if err := session.Check(t.Context()); err == nil {
		t.Error("Check() = nil on a closed session, want an error")
	}
}

func newSession(t *testing.T, hosts ...string) *cassandra.Session {
	t.Helper()

	session, err := cassandra.NewSession(hosts...)
	if err != nil {
		t.Fatalf("NewSession(%q): %v", hosts, err)
	}

	t.Cleanup(session.Close)

	return session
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
