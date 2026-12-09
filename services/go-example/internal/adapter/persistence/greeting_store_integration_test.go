// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package persistence_test

import (
	"fmt"
	"net/url"
	"sync/atomic"
	"testing"

	"github.com/jackc/pgx/v5"
	"github.com/testcontainers/testcontainers-go"
	"github.com/testcontainers/testcontainers-go/modules/postgres"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/persistence"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

func TestPostgresGreetingStore(t *testing.T) {
	t.Parallel()

	container, err := postgres.Run(t.Context(), testsupport.ComposeImage(t, "postgres"), postgres.BasicWaitStrategies())
	testcontainers.CleanupContainer(t, container)

	if err != nil {
		t.Fatalf("start postgres: %v", err)
	}

	adminURL, err := container.ConnectionString(t.Context(), "sslmode=disable")
	if err != nil {
		t.Fatalf("resolve connection string: %v", err)
	}

	var databases atomic.Int64

	newDatabase := func(t *testing.T) string {
		t.Helper()

		database := fmt.Sprintf("greeting_store_%d", databases.Add(1))
		createDatabase(t, adminURL, database)

		return databaseURL(t, adminURL, database)
	}

	testsupport.GreetingStoreContract(t, func(t *testing.T) domain.GreetingStore {
		t.Helper()

		return openStore(t, newDatabase(t))
	})

	t.Run("fails to open a database that does not exist", func(t *testing.T) {
		t.Parallel()

		store, err := persistence.OpenPostgresGreetingStore(t.Context(), databaseURL(t, adminURL, "missing"))
		if err == nil {
			store.Close()
			t.Fatal("OpenPostgresGreetingStore(missing database) returned no error")
		}
	})

	t.Run("fails to save or read once closed", func(t *testing.T) {
		t.Parallel()

		store := openStore(t, newDatabase(t))
		store.Close()

		if err := store.Save(t.Context(), "Hello, Ren Football!"); err == nil {
			t.Error("Save() on a closed store returned no error")
		}

		if messages, err := store.Messages(t.Context()); err == nil {
			t.Errorf("Messages() on a closed store = %q, want an error", messages)
		}
	})
}

func openStore(t *testing.T, connString string) *persistence.PostgresGreetingStore {
	t.Helper()

	store, err := persistence.OpenPostgresGreetingStore(t.Context(), connString)
	if err != nil {
		t.Fatalf("open store: %v", err)
	}

	t.Cleanup(store.Close)

	return store
}

func databaseURL(t *testing.T, adminURL, database string) string {
	t.Helper()

	parsed, err := url.Parse(adminURL)
	if err != nil {
		t.Fatalf("parse connection string: %v", err)
	}

	parsed.Path = "/" + database

	return parsed.String()
}

func createDatabase(t *testing.T, adminURL, database string) {
	t.Helper()

	connection, err := pgx.Connect(t.Context(), adminURL)
	if err != nil {
		t.Fatalf("connect: %v", err)
	}

	defer func() { _ = connection.Close(t.Context()) }()

	if _, err := connection.Exec(t.Context(), "CREATE DATABASE "+pgx.Identifier{database}.Sanitize()); err != nil {
		t.Fatalf("create database %s: %v", database, err)
	}
}
