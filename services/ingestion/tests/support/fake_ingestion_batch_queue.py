# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import threading
from collections.abc import Iterable, Sequence
from datetime import datetime
from uuid import NAMESPACE_URL, UUID, uuid5

from opentelemetry.trace.propagation.tracecontext import TraceContextTextMapPropagator

from ingestion.domain.edition import Edition
from ingestion.domain.ingestion_batch import (
    IngestionBatch,
    IngestionBatchIngested,
    IngestionBatchNotFoundError,
    IngestionBatchNotReopenableError,
    IngestionBatchState,
)
from ingestion.domain.ingestion_batch_queue import (
    IngestionBatchFilter,
    IngestionBatchPage,
    OutboxEvent,
    Publish,
    Work,
)

_TRACE_CONTEXT = TraceContextTextMapPropagator()


class FakeIngestionBatchQueue:
    """In-memory IngestionBatchQueue holding ``batches`` and an empty outbox, safe to share between threads;
    ``reachable`` says what ``ready`` answers."""

    def __init__(self, batches: Iterable[IngestionBatch] = (), *, reachable: bool = True) -> None:
        self._batches = {batch.id: batch for batch in batches}
        self._held: set[UUID] = set()
        self._outbox: list[OutboxEvent] = []
        self._published: set[int] = set()
        self._lock = threading.Lock()
        self._outbox_hold = threading.Lock()
        self.reachable = reachable

    def get(self, batch_id: UUID) -> IngestionBatch:
        with self._lock:
            if batch_id not in self._batches:
                raise IngestionBatchNotFoundError(batch_id)
            return self._batches[batch_id]

    def list(self, batch_filter: IngestionBatchFilter, offset: int, limit: int) -> IngestionBatchPage:
        with self._lock:
            kept = sorted(
                (batch for batch in self._batches.values() if _keeps(batch_filter, batch)),
                key=lambda batch: (batch.match, str(batch.id)),
            )
        return IngestionBatchPage(kept[offset : offset + limit], len(kept))

    def plan(self, edition: Edition, commit: str, matches: Sequence[int]) -> int:
        with self._lock:
            planned = {(batch.match, batch.commit) for batch in self._batches.values()}
            new = [match for match in dict.fromkeys(matches) if (match, commit) not in planned]
            for match in new:
                batch = IngestionBatch.planned(uuid5(NAMESPACE_URL, f"{match}@{commit}"), match, edition, commit)
                self._batches[batch.id] = batch
        return len(new)

    def work_next(self, now: datetime, work: Work) -> IngestionBatch | None:
        with self._lock:
            due = sorted(
                (batch for batch in self._batches.values() if batch.id not in self._held and _due(batch, now)),
                key=lambda batch: (batch.match, str(batch.id)),
            )
            if not due:
                return None
            held = due[0]
            self._held.add(held.id)
        try:
            result = work(held)
            trace_context: dict[str, str] = {}
            _TRACE_CONTEXT.inject(trace_context)
            with self._lock:
                if isinstance(result, IngestionBatchIngested):
                    self._outbox.append(OutboxEvent(len(self._outbox) + 1, result, trace_context))
                    result = result.batch
                self._batches[held.id] = result
            return result
        finally:
            with self._lock:
                self._held.discard(held.id)

    def publish_pending(self, limit: int, publish: Publish) -> int:
        if not self._outbox_hold.acquire(blocking=False):
            return 0
        try:
            with self._lock:
                pending = [event for event in self._outbox if event.position not in self._published][:limit]
            if not pending:
                return 0
            publish(pending)
            with self._lock:
                self._published.update(event.position for event in pending)
            return len(pending)
        finally:
            self._outbox_hold.release()

    def pending_events(self) -> int:
        with self._lock:
            return len(self._outbox) - len(self._published)

    def reopen(self, batch_id: UUID) -> IngestionBatch:
        with self._lock:
            if batch_id not in self._batches:
                raise IngestionBatchNotFoundError(batch_id)
            reopened = self._batches[batch_id].reopen()
            self._batches[batch_id] = reopened
            return reopened

    def reopen_all(self, state: IngestionBatchState) -> int:
        if not state.reopenable:
            raise IngestionBatchNotReopenableError(state)
        with self._lock:
            reopened = [batch.reopen() for batch in self._batches.values() if batch.state is state]
            self._batches.update((batch.id, batch) for batch in reopened)
        return len(reopened)

    def ready(self) -> bool:
        return self.reachable


def _keeps(batch_filter: IngestionBatchFilter, batch: IngestionBatch) -> bool:
    return (
        batch_filter.competition in (None, batch.edition.competition)
        and batch_filter.season in (None, batch.edition.season)
        and batch_filter.state in (None, batch.state)
    )


def _due(batch: IngestionBatch, now: datetime) -> bool:
    return batch.state is IngestionBatchState.PENDING and (
        batch.next_attempt_at is None or batch.next_attempt_at <= now
    )
