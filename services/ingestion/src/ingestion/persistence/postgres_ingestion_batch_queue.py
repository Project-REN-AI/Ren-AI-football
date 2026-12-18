# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence
from datetime import datetime
from typing import Any
from uuid import UUID, uuid4

import psycopg
from opentelemetry import trace
from opentelemetry.trace import TracerProvider
from opentelemetry.trace.propagation.tracecontext import TraceContextTextMapPropagator
from psycopg import sql
from psycopg.types.json import Jsonb
from psycopg_pool import ConnectionPool

from ingestion.domain.edition import Edition
from ingestion.domain.ingestion_batch import (
    IngestionBatch,
    IngestionBatchIngested,
    IngestionBatchNotFoundError,
    IngestionBatchNotReopenableError,
    IngestionBatchState,
)
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter, IngestionBatchPage, OutboxEvent, Publish, Work
from ingestion.domain.open_data_schema import SchemaValidation
from ingestion.domain.open_data_source import OpenDataFileKind
from ingestion.domain.raw_record import RawObject, RawRecordVersion

DEFAULT_POOL_SIZE = 4
_COLUMNS = sql.SQL("id, match, competition, season, commit, state, attempts, reason, next_attempt_at")
_READY_TIMEOUT_SECONDS = 2
_PLAN = (
    "INSERT INTO ingestion_batches (id, match, competition, season, commit, state, attempts)"
    " SELECT planned.id, planned.match, %s, %s, %s, 'PENDING', 0"
    " FROM unnest(%s::uuid[], %s::bigint[]) AS planned(id, match)"
    " ON CONFLICT (match, commit) DO NOTHING"
)
_NEXT_DUE = sql.SQL(
    "SELECT {} FROM ingestion_batches"
    " WHERE state = 'PENDING' AND (next_attempt_at IS NULL OR next_attempt_at <= %s)"
    " ORDER BY match, id LIMIT 1 FOR UPDATE SKIP LOCKED"
).format(_COLUMNS)
_HOLD = sql.SQL("SELECT {} FROM ingestion_batches WHERE id = %s FOR UPDATE").format(_COLUMNS)
_REOPENING_LOCK_TIMEOUT = "SET LOCAL lock_timeout = '100ms'"
_COMMITTED_STATE = "SELECT state FROM ingestion_batches WHERE id = %s"
_HOLD_IN_STATE = sql.SQL("SELECT {} FROM ingestion_batches WHERE state = %s ORDER BY id FOR UPDATE").format(_COLUMNS)
_KEEP_WORKED = "UPDATE ingestion_batches SET state = %s, attempts = %s, reason = %s, next_attempt_at = %s WHERE id = %s"
_KEEP_EVENT = "INSERT INTO outbox (batch_id, event, trace_context) VALUES (%s, %s, %s)"
_OUTBOX_LOCK_KEY = 0x6F7574626F78
_HOLD_OUTBOX = "SELECT pg_try_advisory_xact_lock(%s)"
_PENDING_EVENTS = (
    "SELECT position, event, trace_context FROM outbox WHERE published_at IS NULL ORDER BY position LIMIT %s"
)
_MARK_PUBLISHED = "UPDATE outbox SET published_at = now() WHERE position = ANY(%s)"
_TRACE_CONTEXT = TraceContextTextMapPropagator()
WORK_SPAN = "ingestion.batch.work"


class PostgresIngestionBatchQueue:
    """IngestionBatchQueue over the ``ingestion_batches`` table of the Postgres database at ``conninfo``, which the
    migrations create, with its events in the ``outbox`` table, through at most ``pool_size`` connections, opened as
    needed. An empty ``conninfo`` takes the connection from the libpq ``PG*`` variables. ``work_next`` holds the batch
    with ``FOR UPDATE SKIP LOCKED`` in a transaction kept open until the work is kept, so a holder whose connection
    ends frees the batch. Only once it holds a batch, ``work_next`` works it and keeps the result inside an
    ``ingestion.batch.work`` span of the ``ingestion`` tracer of ``tracer_provider`` (the global one when ``None``),
    child of the span current at the call, whose trace context the outbox keeps with the event; with no batch due
    it starts no span. ``publish_pending`` holds the outbox with a transaction-level advisory lock, so one caller
    across every replica publishes at a time. ``close`` closes the connections."""

    def __init__(
        self,
        conninfo: str = "",
        *,
        pool_size: int = DEFAULT_POOL_SIZE,
        tracer_provider: TracerProvider | None = None,
    ) -> None:
        self._conninfo = conninfo
        self._tracer = trace.get_tracer("ingestion", tracer_provider=tracer_provider)
        self._pool = ConnectionPool(
            conninfo, min_size=0, max_size=pool_size, open=True, check=ConnectionPool.check_connection
        )

    def get(self, batch_id: UUID) -> IngestionBatch:
        query = sql.SQL("SELECT {} FROM ingestion_batches WHERE id = %s").format(_COLUMNS)
        with self._pool.connection() as connection:
            row = connection.execute(query, (batch_id,)).fetchone()
        if row is None:
            raise IngestionBatchNotFoundError(batch_id)
        return _batch(row)

    def list(self, batch_filter: IngestionBatchFilter, offset: int, limit: int) -> IngestionBatchPage:
        kept = [(column, value) for column, value in _filter_columns(batch_filter) if value is not None]
        conditions = [sql.SQL("{} = %s").format(sql.Identifier(column)) for column, _ in kept]
        params = [value for _, value in kept]
        where = sql.SQL(" WHERE ") + sql.SQL(" AND ").join(conditions) if conditions else sql.SQL("")
        page = sql.SQL("SELECT {} FROM ingestion_batches{} ORDER BY match, id OFFSET %s LIMIT %s")
        count = sql.SQL("SELECT count(*) FROM ingestion_batches{}")
        with self._pool.connection() as connection:
            connection.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ")
            rows = connection.execute(page.format(_COLUMNS, where), [*params, offset, limit]).fetchall()
            [(total,)] = connection.execute(count.format(where), params).fetchall()
        return IngestionBatchPage([_batch(row) for row in rows], total)

    def plan(self, edition: Edition, commit: str, matches: Sequence[int]) -> int:
        distinct = list(dict.fromkeys(matches))
        with self._pool.connection() as connection:
            planned = connection.execute(
                _PLAN,
                (edition.competition, edition.season, commit, [uuid4() for _ in distinct], distinct),
            )
            return planned.rowcount

    def work_next(self, now: datetime, work: Work) -> IngestionBatch | None:
        with self._pool.connection() as connection:
            row = connection.execute(_NEXT_DUE, (now,)).fetchone()
            if row is None:
                return None
            held = _batch(row)
            attributes: dict[str, str | int] = {"ingestion.batch.id": str(held.id), "ingestion.batch.match": held.match}
            with self._tracer.start_as_current_span(WORK_SPAN, attributes=attributes):
                result = work(held)
                worked = result.batch if isinstance(result, IngestionBatchIngested) else result
                connection.execute(_KEEP_WORKED, _kept(worked))
                if isinstance(result, IngestionBatchIngested):
                    trace_context: dict[str, str] = {}
                    _TRACE_CONTEXT.inject(trace_context)
                    connection.execute(_KEEP_EVENT, (held.id, Jsonb(_event_document(result)), Jsonb(trace_context)))
        return worked

    def publish_pending(self, limit: int, publish: Publish) -> int:
        with self._pool.connection() as connection:
            [(held,)] = connection.execute(_HOLD_OUTBOX, (_OUTBOX_LOCK_KEY,)).fetchall()
            if not held:
                return 0
            pending = [
                OutboxEvent(position, _event(document), trace_context)
                for position, document, trace_context in connection.execute(_PENDING_EVENTS, (limit,))
            ]
            if not pending:
                return 0
            publish(pending)
            connection.execute(_MARK_PUBLISHED, ([event.position for event in pending],))
        return len(pending)

    def pending_events(self) -> int:
        with self._pool.connection() as connection:
            [(pending,)] = connection.execute("SELECT count(*) FROM outbox WHERE published_at IS NULL").fetchall()
        return int(pending)

    def reopen(self, batch_id: UUID) -> IngestionBatch:
        with self._pool.connection() as connection:
            row = _hold_for_reopening(connection, batch_id)
            if row is None:
                raise IngestionBatchNotFoundError(batch_id)
            reopened = _batch(row).reopen()
            connection.execute(_KEEP_WORKED, _kept(reopened))
        return reopened

    def reopen_all(self, state: IngestionBatchState) -> int:
        if not state.reopenable:
            raise IngestionBatchNotReopenableError(state)
        with self._pool.connection() as connection:
            reopened = [_batch(row).reopen() for row in _hold_in_state(connection, state)]
            with connection.cursor() as cursor:
                cursor.executemany(_KEEP_WORKED, [_kept(batch) for batch in reopened])
        return len(reopened)

    def ready(self) -> bool:
        """Whether the database answers a query within a few seconds."""
        try:
            with psycopg.connect(self._conninfo, connect_timeout=_READY_TIMEOUT_SECONDS) as connection:
                connection.execute("SELECT 1")
        except psycopg.Error:
            return False
        return True

    def close(self) -> None:
        self._pool.close()


def _hold_for_reopening(connection: psycopg.Connection[Any], batch_id: UUID) -> tuple[Any, ...] | None:
    while True:
        connection.execute(_REOPENING_LOCK_TIMEOUT)
        try:
            row: tuple[Any, ...] | None = connection.execute(_HOLD, (batch_id,)).fetchone()
            return row
        except psycopg.errors.LockNotAvailable:
            connection.rollback()
        committed = connection.execute(_COMMITTED_STATE, (batch_id,)).fetchone()
        if committed is not None and not IngestionBatchState(committed[0]).reopenable:
            raise IngestionBatchNotReopenableError(IngestionBatchState(committed[0]), batch_id)


def _hold_in_state(connection: psycopg.Connection[Any], state: IngestionBatchState) -> list[tuple[Any, ...]]:
    while True:
        connection.execute(_REOPENING_LOCK_TIMEOUT)
        try:
            rows: list[tuple[Any, ...]] = connection.execute(_HOLD_IN_STATE, (state.value,)).fetchall()
            return rows
        except psycopg.errors.LockNotAvailable:
            connection.rollback()


def _kept(batch: IngestionBatch) -> tuple[object, ...]:
    return batch.state.value, batch.attempts, batch.reason, batch.next_attempt_at, batch.id


def _filter_columns(batch_filter: IngestionBatchFilter) -> list[tuple[str, object]]:
    state = None if batch_filter.state is None else batch_filter.state.value
    return [("competition", batch_filter.competition), ("season", batch_filter.season), ("state", state)]


def _batch(row: tuple[Any, ...]) -> IngestionBatch:
    batch_id, match, competition, season, commit, state, attempts, reason, next_attempt_at = row
    return IngestionBatch(
        id=batch_id,
        match=match,
        edition=Edition(competition, season),
        commit=commit,
        state=IngestionBatchState(state),
        attempts=attempts,
        reason=reason,
        next_attempt_at=next_attempt_at,
    )


def _event_document(event: IngestionBatchIngested) -> dict[str, Any]:
    batch = event.batch
    return {
        "batch": {
            "id": str(batch.id),
            "match": batch.match,
            "competition": batch.edition.competition,
            "season": batch.edition.season,
            "commit": batch.commit,
            "state": batch.state.value,
            "attempts": batch.attempts,
            "reason": batch.reason,
            "next_attempt_at": None if batch.next_attempt_at is None else batch.next_attempt_at.isoformat(),
        },
        "raw_records": {
            kind.value: {
                "number": version.number,
                "commit": version.commit,
                "key": version.object.key,
                "sha256": version.object.sha256,
                "size": version.object.size,
                "validation_error": version.validation.error,
            }
            for kind, version in event.raw_records.items()
        },
    }


def _event(document: dict[str, Any]) -> IngestionBatchIngested:
    batch = document["batch"]
    next_attempt_at = batch["next_attempt_at"]
    return IngestionBatchIngested(
        IngestionBatch(
            id=UUID(batch["id"]),
            match=batch["match"],
            edition=Edition(batch["competition"], batch["season"]),
            commit=batch["commit"],
            state=IngestionBatchState(batch["state"]),
            attempts=batch["attempts"],
            reason=batch["reason"],
            next_attempt_at=None if next_attempt_at is None else datetime.fromisoformat(next_attempt_at),
        ),
        {
            OpenDataFileKind(kind): RawRecordVersion(
                version["number"],
                version["commit"],
                RawObject(version["key"], version["sha256"], version["size"]),
                SchemaValidation(version["validation_error"]),
            )
            for kind, version in document["raw_records"].items()
        },
    )
