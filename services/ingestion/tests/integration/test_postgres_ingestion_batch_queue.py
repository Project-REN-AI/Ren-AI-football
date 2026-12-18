# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator
from uuid import uuid4

import psycopg
import pytest
from opentelemetry import trace
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import SimpleSpanProcessor
from opentelemetry.sdk.trace.export.in_memory_span_exporter import InMemorySpanExporter
from psycopg import sql
from psycopg.conninfo import make_conninfo
from support.compose import compose_image
from support.ingestion_batch_queue_contract import NOW, IngestionBatchQueueContract, QueueHolding, ingest
from support.ingestion_batches import ingestion_batch
from testcontainers.community.postgres import PostgresContainer

from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchState
from ingestion.domain.ingestion_batch_queue import OutboxEvent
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
            for batch in batches:
                keep(empty_database, batch)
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


def test_migrating_indexes_the_pending_outbox_events(empty_database: str) -> None:
    migrate(empty_database)

    with psycopg.connect(empty_database) as connection:
        [(definition,)] = connection.execute(
            "SELECT indexdef FROM pg_indexes WHERE indexname = 'outbox_pending'"
        ).fetchall()
    assert definition.endswith('("position") WHERE (published_at IS NULL)')


def keep(conninfo: str, batch: IngestionBatch) -> None:
    with psycopg.connect(conninfo) as connection:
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


def outbox_rows(conninfo: str) -> list[tuple[object, ...]]:
    with psycopg.connect(conninfo) as connection:
        return connection.execute("SELECT batch_id, published_at FROM outbox ORDER BY position").fetchall()


def test_ingesting_keeps_the_batch_ingested_and_one_pending_event_of_it(empty_database: str) -> None:
    migrate(empty_database)
    pending = ingestion_batch(1)
    keep(empty_database, pending)
    queue = PostgresIngestionBatchQueue(empty_database)
    try:
        queue.work_next(NOW, ingest)
        state = queue.get(pending.id).state
    finally:
        queue.close()

    assert (state, outbox_rows(empty_database)) == (IngestionBatchState.INGESTED, [(pending.id, None)])


def test_a_refused_event_leaves_the_batch_pending_with_no_event(empty_database: str) -> None:
    migrate(empty_database)
    pending = ingestion_batch(1)
    keep(empty_database, pending)
    with psycopg.connect(empty_database) as connection:
        connection.execute("ALTER TABLE outbox ADD CONSTRAINT refuse_every_event CHECK (false) NOT VALID")
    queue = PostgresIngestionBatchQueue(empty_database)
    try:
        with pytest.raises(psycopg.errors.CheckViolation, match="refuse_every_event"):
            queue.work_next(NOW, ingest)
        kept = queue.get(pending.id)
    finally:
        queue.close()

    assert (kept, outbox_rows(empty_database)) == (pending, [])


def test_works_a_held_batch_in_one_span_whose_context_the_event_keeps(empty_database: str) -> None:
    migrate(empty_database)
    pending = ingestion_batch(1, match=3857256)
    keep(empty_database, pending)
    spans = InMemorySpanExporter()
    tracer_provider = TracerProvider()
    tracer_provider.add_span_processor(SimpleSpanProcessor(spans))
    queue = PostgresIngestionBatchQueue(empty_database, tracer_provider=tracer_provider)
    published: list[OutboxEvent] = []
    try:
        queue.work_next(NOW, ingest)
        queue.work_next(NOW, ingest)
        queue.publish_pending(10, published.extend)
    finally:
        queue.close()

    [span] = spans.get_finished_spans()
    assert span.context is not None
    [outbox_event] = published
    assert (span.name, dict(span.attributes or {})) == (
        "ingestion.batch.work",
        {"ingestion.batch.id": str(pending.id), "ingestion.batch.match": 3857256},
    )
    _, trace_id, span_id, _ = outbox_event.trace_context["traceparent"].split("-")
    assert (trace_id, span_id) == (
        trace.format_trace_id(span.context.trace_id),
        trace.format_span_id(span.context.span_id),
    )


def test_works_no_span_while_no_batch_is_due(empty_database: str) -> None:
    migrate(empty_database)
    spans = InMemorySpanExporter()
    tracer_provider = TracerProvider()
    tracer_provider.add_span_processor(SimpleSpanProcessor(spans))
    queue = PostgresIngestionBatchQueue(empty_database, tracer_provider=tracer_provider)
    try:
        worked = queue.work_next(NOW, ingest)
    finally:
        queue.close()

    assert (worked, spans.get_finished_spans()) == (None, ())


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
