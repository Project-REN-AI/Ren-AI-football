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
)

var (
	errNoHosts = errors.New("no cassandra hosts")
	errClosed  = errors.New("cassandra session is closed")
)

// Session is a connection to a Cassandra cluster that opens on first use, so
// the service starts, and stays up, while the cluster is out. It implements
// domain.ReadinessCheck and is safe for concurrent use.
type Session struct {
	cluster *gocql.ClusterConfig
	turn    chan struct{}
	opened  *gocql.Session
	closed  bool
}

// NewSession returns a Session with the cluster reachable at hosts, each one
// a host or host:port, without connecting to it. Close releases it.
func NewSession(hosts ...string) (*Session, error) {
	if len(hosts) == 0 {
		return nil, errNoHosts
	}

	cluster := gocql.NewCluster(hosts...)
	cluster.ConnectTimeout = requestTimeout
	cluster.Timeout = requestTimeout
	cluster.ReconnectInterval = reconnectInterval
	cluster.Consistency = gocql.One

	return &Session{cluster: cluster, turn: make(chan struct{}, 1)}, nil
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
		s.opened.Close()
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

	session, err := s.cluster.CreateSession()
	if err != nil {
		return nil, err
	}

	s.opened = session

	return session, nil
}
