// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package cassandra

import (
	"embed"
	"fmt"
	"io/fs"
	"path"
	"strconv"
	"strings"
	"time"

	gocql "github.com/apache/cassandra-gocql-driver/v2"
)

const migrationTimeout = 30 * time.Second

const (
	createKeyspace = `CREATE KEYSPACE IF NOT EXISTS live
		WITH replication = {'class': 'SimpleStrategy', 'replication_factor': 1}`
	createSchemaMigrations = `CREATE TABLE IF NOT EXISTS live.schema_migrations (
		version int PRIMARY KEY, name text, applied_at timestamp)`
)

//go:embed migrations/*.cql
var migrationFiles embed.FS

func migrate(session *gocql.Session) error {
	for _, statement := range []string{createKeyspace, createSchemaMigrations} {
		if err := session.Query(statement).Exec(); err != nil {
			return err
		}
	}

	files, err := fs.Glob(migrationFiles, "migrations/*.cql")
	if err != nil {
		return err
	}

	for _, file := range files {
		if err := apply(session, file); err != nil {
			return fmt.Errorf("apply %s: %w", file, err)
		}
	}

	return nil
}

func apply(session *gocql.Session, file string) error {
	number, _, _ := strings.Cut(path.Base(file), "_")

	version, err := strconv.Atoi(number)
	if err != nil {
		return err
	}

	var applied int
	if err := session.Query("SELECT COUNT(*) FROM live.schema_migrations WHERE version = ?", version).Scan(&applied); err != nil {
		return err
	}

	if applied > 0 {
		return nil
	}

	statement, err := migrationFiles.ReadFile(file)
	if err != nil {
		return err
	}

	if err := session.Query(string(statement)).Exec(); err != nil {
		return err
	}

	return session.Query("INSERT INTO live.schema_migrations (version, name, applied_at) VALUES (?, ?, toTimestamp(now()))",
		version, path.Base(file)).Exec()
}
