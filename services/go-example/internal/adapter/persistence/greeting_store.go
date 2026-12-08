// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package persistence holds the adapters of the domain ports that keep state
// in Postgres.
package persistence

import (
	"context"
	"fmt"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

const createGreetingsTable = `CREATE TABLE IF NOT EXISTS greetings (
	id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
	message text NOT NULL
)`

// PostgresGreetingStore is the domain.GreetingStore over a Postgres database.
type PostgresGreetingStore struct {
	pool *pgxpool.Pool
}

// OpenPostgresGreetingStore connects to the Postgres database at connString
// and creates its greetings table if missing. Close releases the connections.
func OpenPostgresGreetingStore(ctx context.Context, connString string) (*PostgresGreetingStore, error) {
	pool, err := pgxpool.New(ctx, connString)
	if err != nil {
		return nil, fmt.Errorf("connect to postgres: %w", err)
	}

	if _, err := pool.Exec(ctx, createGreetingsTable); err != nil {
		pool.Close()

		return nil, fmt.Errorf("create greetings table: %w", err)
	}

	return &PostgresGreetingStore{pool: pool}, nil
}

// Save appends message to the greetings table.
func (s *PostgresGreetingStore) Save(ctx context.Context, message string) error {
	if _, err := s.pool.Exec(ctx, "INSERT INTO greetings (message) VALUES ($1)", message); err != nil {
		return fmt.Errorf("save greeting: %w", err)
	}

	return nil
}

// Messages returns the saved messages in save order.
func (s *PostgresGreetingStore) Messages(ctx context.Context) ([]string, error) {
	// pgx reports a failed Query again through the Rows it returns: https://pkg.go.dev/github.com/jackc/pgx/v5#Conn.Query
	rows, _ := s.pool.Query(ctx, "SELECT message FROM greetings ORDER BY id")

	messages, err := pgx.CollectRows(rows, pgx.RowTo[string])
	if err != nil {
		return nil, fmt.Errorf("read greetings: %w", err)
	}

	return messages, nil
}

// Close releases the connections to the database.
func (s *PostgresGreetingStore) Close() {
	s.pool.Close()
}
