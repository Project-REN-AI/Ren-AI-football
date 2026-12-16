# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import re
from dataclasses import dataclass
from importlib.resources import files

import psycopg

import ingestion.persistence

_MIGRATION_FILE = re.compile(r"(?P<version>\d{4})_[a-z0-9_]+\.sql")
_LOCK_KEY = 0x696E67657374
_CREATE_HISTORY = (
    "CREATE TABLE IF NOT EXISTS schema_migrations ("
    "version integer PRIMARY KEY, name text NOT NULL, applied_at timestamptz NOT NULL DEFAULT now())"
)


@dataclass(frozen=True)
class Migration:
    version: int
    name: str
    sql: str


def migrations() -> list[Migration]:
    """Return the versioned migrations packaged with the service, by version."""
    found = []
    for resource in files(ingestion.persistence).joinpath("migrations").iterdir():
        if matched := _MIGRATION_FILE.fullmatch(resource.name):
            found.append(Migration(int(matched["version"]), resource.name, resource.read_text()))
    return sorted(found, key=lambda migration: migration.version)


def migrate(conninfo: str) -> list[str]:
    """Apply, in one transaction and in version order, every migration the database at ``conninfo`` has not
    recorded yet, and return their names. Concurrent callers wait on a transaction-level advisory lock, so each
    migration runs once."""
    with psycopg.connect(conninfo) as connection, connection.transaction():
        connection.execute("SELECT pg_advisory_xact_lock(%s)", (_LOCK_KEY,))
        connection.execute(_CREATE_HISTORY)
        applied = {version for (version,) in connection.execute("SELECT version FROM schema_migrations")}
        pending = [migration for migration in migrations() if migration.version not in applied]
        for migration in pending:
            connection.execute(migration.sql.encode())
            connection.execute(
                "INSERT INTO schema_migrations (version, name) VALUES (%s, %s)", (migration.version, migration.name)
            )
    return [migration.name for migration in pending]
