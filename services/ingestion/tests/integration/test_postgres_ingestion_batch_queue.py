# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator
from uuid import uuid4

import psycopg
import pytest
from psycopg import sql
from psycopg.conninfo import make_conninfo
from support.compose import compose_image
from support.ingestion_batch_queue_contract import IngestionBatchQueueContract, QueueHolding
from testcontainers.community.postgres import PostgresContainer

from ingestion.domain.ingestion_batch import IngestionBatch
from ingestion.persistence.migrations import migrate, migrations
from ingestion.persistence.postgres_ingestion_batch_queue import PostgresIngestionBatchQueue

INSERT = (
    "INSERT INTO ingestion_batches (id, match, competition, season, commit, state, attempts, reason, next_attempt_at)"
    " VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)"
)
UNREACHABLE = "host=127.0.0.1 port=1 dbname=ingestion user=ingestion"


@pytest.fixture(scope="module")
def postgres() -> Iterator[PostgresContainer]:
    with PostgresContainer(compose_image("postgres"), driver=None) as container:
        yield container


@pytest.fixture
def empty_database(postgres: PostgresContainer) -> str:
    database = f"ingestion_{uuid4().hex}"
    with psycopg.connect(postgres.get_connection_url(), autocommit=True) as connection:
        connection.execute(sql.SQL("CREATE DATABASE {}").format(sql.Identifier(database)))
    return make_conninfo(postgres.get_connection_url(), dbname=database)


class TestPostgresIngestionBatchQueue(IngestionBatchQueueContract):
    @pytest.fixture
    def queue_holding(self, empty_database: str) -> Iterator[QueueHolding]:
        migrate(empty_database)
        queues: list[PostgresIngestionBatchQueue] = []

        def holding(batches: list[IngestionBatch]) -> PostgresIngestionBatchQueue:
            with psycopg.connect(empty_database) as connection:
                for batch in batches:
                    connection.execute(
                        INSERT,
                        (
                            batch.id,
                            batch.match,
                            batch.edition.competition,
                            batch.edition.season,
                            batch.commit,
                            batch.state.value,
                            batch.attempts,
                            batch.reason,
                            batch.next_attempt_at,
                        ),
                    )
            queue = PostgresIngestionBatchQueue(empty_database)
            queues.append(queue)
            return queue

        yield holding
        for queue in queues:
            queue.close()


def test_migrating_applies_every_migration_once(empty_database: str) -> None:
    every_migration = [migration.name for migration in migrations()]

    assert (migrate(empty_database), migrate(empty_database)) == (every_migration, [])


def test_migrating_creates_the_ingestion_batches_table(empty_database: str) -> None:
    migrate(empty_database)

    with psycopg.connect(empty_database) as connection:
        [(table,)] = connection.execute("SELECT to_regclass('ingestion_batches')::text").fetchall()
    assert table == "ingestion_batches"


def test_migrating_indexes_the_pending_batches(empty_database: str) -> None:
    migrate(empty_database)

    with psycopg.connect(empty_database) as connection:
        [(definition,)] = connection.execute(
            "SELECT indexdef FROM pg_indexes WHERE indexname = 'ingestion_batches_pending'"
        ).fetchall()
    assert definition.endswith("(match, id) WHERE (state = 'PENDING'::text)")


def test_is_ready_while_the_database_answers(empty_database: str) -> None:
    queue = PostgresIngestionBatchQueue(empty_database)
    try:
        assert queue.ready()
    finally:
        queue.close()


def test_is_not_ready_while_the_database_is_unreachable() -> None:
    queue = PostgresIngestionBatchQueue(UNREACHABLE)
    try:
        assert not queue.ready()
    finally:
        queue.close()
