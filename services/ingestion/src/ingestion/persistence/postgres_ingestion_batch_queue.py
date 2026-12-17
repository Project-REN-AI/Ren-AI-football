# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence
from typing import Any
from uuid import UUID, uuid4

import psycopg
from psycopg import sql

from ingestion.domain.edition import Edition
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchNotFoundError, IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter, IngestionBatchPage

_COLUMNS = sql.SQL("id, match, competition, season, commit, state, attempts, reason, next_attempt_at")
_READY_TIMEOUT_SECONDS = 2
_PLAN = (
    "INSERT INTO ingestion_batches (id, match, competition, season, commit, state, attempts)"
    " SELECT planned.id, planned.match, %s, %s, %s, 'PENDING', 0"
    " FROM unnest(%s::uuid[], %s::bigint[]) AS planned(id, match)"
    " ON CONFLICT (match, commit) DO NOTHING"
)


class PostgresIngestionBatchQueue:
    """IngestionBatchQueue over the ``ingestion_batches`` table of the Postgres database at ``conninfo``, which the
    migrations create. An empty ``conninfo`` takes the connection from the libpq ``PG*`` variables."""

    def __init__(self, conninfo: str = "") -> None:
        self._conninfo = conninfo

    def get(self, batch_id: UUID) -> IngestionBatch:
        query = sql.SQL("SELECT {} FROM ingestion_batches WHERE id = %s").format(_COLUMNS)
        with psycopg.connect(self._conninfo) as connection:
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
        with psycopg.connect(self._conninfo) as connection:
            connection.isolation_level = psycopg.IsolationLevel.REPEATABLE_READ
            rows = connection.execute(page.format(_COLUMNS, where), [*params, offset, limit]).fetchall()
            [(total,)] = connection.execute(count.format(where), params).fetchall()
        return IngestionBatchPage([_batch(row) for row in rows], total)

    def plan(self, edition: Edition, commit: str, matches: Sequence[int]) -> int:
        distinct = list(dict.fromkeys(matches))
        with psycopg.connect(self._conninfo) as connection:
            planned = connection.execute(
                _PLAN,
                (edition.competition, edition.season, commit, [uuid4() for _ in distinct], distinct),
            )
            return planned.rowcount

    def ready(self) -> bool:
        """Whether the database answers a query within a few seconds."""
        try:
            with psycopg.connect(self._conninfo, connect_timeout=_READY_TIMEOUT_SECONDS) as connection:
                connection.execute("SELECT 1")
        except psycopg.Error:
            return False
        return True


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
