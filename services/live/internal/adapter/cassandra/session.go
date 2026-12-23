// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package cassandra holds the adapters of the domain ports over Cassandra.
package cassandra

import (
	"context"
	"errors"
	"fmt"
	"time"

	gocql "github.com/apache/cassandra-gocql-driver/v2"
)

const (
	requestTimeout    = 2 * time.Second
	reconnectInterval = 5 * time.Second
	closeTimeout      = 2 * time.Second
)

var (
	errNoHosts = errors.New("no cassandra hosts")
	errClosed  = errors.New("cassandra session is closed")
)

// Session is a connection to a Cassandra cluster that opens on first use, so
// the service starts, and stays up, while the cluster is out. Opening applies
// the migrations the cluster lacks. It implements domain.ReadinessCheck and is
// safe for concurrent use.
type Session struct {
	hosts  []string
	turn   chan struct{}
	opened *gocql.Session
	closed bool
}

// NewSession returns a Session with the cluster reachable at hosts, each one
// a host or host:port, without connecting to it. Close releases it.
func NewSession(hosts ...string) (*Session, error) {
	if len(hosts) == 0 {
		return nil, errNoHosts
	}

	return &Session{hosts: hosts, turn: make(chan struct{}, 1)}, nil
}

func (s *Session) connectWithin(timeout time.Duration) (*gocql.Session, error) {
	cluster := gocql.NewCluster(s.hosts...)
	cluster.ConnectTimeout = requestTimeout
	cluster.Timeout = timeout
	cluster.ReconnectInterval = reconnectInterval
	cluster.Consistency = gocql.One

	return cluster.CreateSession()
}

func (s *Session) migrated() error {
	session, err := s.connectWithin(migrationTimeout)
	if err != nil {
		return err
	}
	defer closeSession(session)

	return migrate(session)
}

// Check asks the cluster for a row every Cassandra has.
func (s *Session) Check(ctx context.Context) error {
	session, err := s.open(ctx)
	if err != nil {
		return fmt.Errorf("connect to cassandra: %w", err)
	}

	if err := session.Query("SELECT key FROM system.local").ExecContext(ctx); err != nil {
		return fmt.Errorf("query cassandra: %w", err)
	}

	return nil
}

// Close releases the connections to the cluster, after which every Check fails.
func (s *Session) Close() {
	s.turn <- struct{}{}
	defer func() { <-s.turn }()

	s.closed = true

	if s.opened != nil {
		closeSession(s.opened)
	}
}

// gocql never returns from Close while the control connection reconnects:
// https://github.com/apache/cassandra-gocql-driver/blob/v2.2.0/control.go#L619
func closeSession(session *gocql.Session) {
	closed := make(chan struct{})

	go func() {
		defer close(closed)

		session.Close()
	}()

	select {
	case <-closed:
	case <-time.After(closeTimeout):
	}
}

func (s *Session) open(ctx context.Context) (*gocql.Session, error) {
	select {
	case s.turn <- struct{}{}:
	case <-ctx.Done():
		return nil, ctx.Err()
	}

	type result struct {
		session *gocql.Session
		err     error
	}

	done := make(chan result, 1)

	go func() {
		defer func() { <-s.turn }()

		session, err := s.connect()
		done <- result{session: session, err: err}
	}()

	select {
	case got := <-done:
		return got.session, got.err
	case <-ctx.Done():
		return nil, ctx.Err()
	}
}

func (s *Session) connect() (*gocql.Session, error) {
	if s.closed {
		return nil, errClosed
	}

	if s.opened != nil {
		return s.opened, nil
	}

	if err := s.migrated(); err != nil {
		return nil, err
	}

	session, err := s.connectWithin(requestTimeout)
	if err != nil {
		return nil, err
	}

	s.opened = session

	return session, nil
}
