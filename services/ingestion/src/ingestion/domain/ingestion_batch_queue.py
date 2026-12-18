# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable, Mapping, Sequence
from dataclasses import dataclass
from datetime import datetime
from typing import Protocol
from uuid import UUID

from ingestion.domain.edition import Edition
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchIngested, IngestionBatchState


@dataclass(frozen=True)
class IngestionBatchFilter:
    """Keeps the Ingestion Batches that match every field given; ``None`` keeps any value."""

    competition: int | None = None
    season: int | None = None
    state: IngestionBatchState | None = None


@dataclass(frozen=True)
class IngestionBatchPage:
    items: list[IngestionBatch]
    total: int


@dataclass(frozen=True)
class OutboxEvent:
    """An event kept in the outbox at ``position``, which grows in the order the events were kept, with the W3C
    trace context current when it was kept."""

    position: int
    event: IngestionBatchIngested
    trace_context: Mapping[str, str]


Work = Callable[[IngestionBatch], IngestionBatch | IngestionBatchIngested]
Publish = Callable[[Sequence[OutboxEvent]], None]


class IngestionBatchQueue(Protocol):
    """Port that keeps the Ingestion Batches."""

    def get(self, batch_id: UUID) -> IngestionBatch:
        """Return the Ingestion Batch with ``batch_id``; raise IngestionBatchNotFoundError if none has it."""

    def list(self, batch_filter: IngestionBatchFilter, offset: int, limit: int) -> IngestionBatchPage:
        """Return at most ``limit`` of the Ingestion Batches that ``batch_filter`` keeps, ordered by StatsBomb Match
        and then by id, after skipping ``offset`` of them, with how many it keeps in all."""

    def plan(self, edition: Edition, commit: str, matches: Sequence[int]) -> int:
        """Keep a new PENDING Ingestion Batch of ``edition`` at ``commit``, without attempts, for each of ``matches``
        that has none at ``commit`` yet, all at once or none, and return how many it kept. A Match has at most one
        Ingestion Batch per commit."""

    def work_next(self, now: datetime, work: Work) -> IngestionBatch | None:
        """Hold the next PENDING Ingestion Batch due at ``now``, with no ``next_attempt_at`` or one not after
        ``now``, that no other caller holds, by StatsBomb Match and then by id; pass it to ``work``, keep the batch
        ``work`` returns in its place, its state, attempts, reason and next attempt, all in one transaction, and
        return it. When ``work`` returns an IngestionBatchIngested, keep its batch and, in the same transaction, the
        event in the outbox with the W3C trace context current at the call. Return ``None`` without calling ``work``
        when no batch is due and free.

        If ``work`` raises, the batch stays as it was, nothing is kept in the outbox, the batch is freed and the error
        goes through. A holder that dies frees the batch."""

    def publish_pending(self, limit: int, publish: Publish) -> int:
        """While no other caller holds the outbox, hold at most ``limit`` of the oldest events not published yet, in
        the order they were kept, pass them to ``publish``, mark them published once it returns, all in one
        transaction, and return how many. Return ``0`` without calling ``publish`` when no event is pending or
        another caller holds the outbox.

        If ``publish`` raises, no event is marked, the outbox is freed and the error goes through."""

    def pending_events(self) -> int:
        """Return how many events of the outbox are not published yet."""

    def reopen(self, batch_id: UUID) -> IngestionBatch:
        """Keep the Ingestion Batch with ``batch_id`` reopened, as ``IngestionBatch.reopen`` returns it, and return
        it; raise IngestionBatchNotFoundError if none has the id, and IngestionBatchNotReopenableError, keeping the
        batch as it is, unless it is FAILED or REJECTED. A batch a ``work_next`` caller holds is PENDING and refused
        within a moment, without waiting for its work; one another reopening holds is reopened, or refused, once
        that reopening ends."""

    def reopen_all(self, state: IngestionBatchState) -> int:
        """Keep every Ingestion Batch in ``state`` reopened, as ``IngestionBatch.reopen`` returns it, all at once,
        and return how many; raise IngestionBatchNotReopenableError, keeping every batch as it is, unless ``state``
        is FAILED or REJECTED. A batch in ``state`` another reopening holds is counted, or not, once that reopening
        ends, as it left the batch; a batch a ``work_next`` caller holds is never waited for."""
