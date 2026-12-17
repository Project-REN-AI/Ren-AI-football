# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable, Sequence
from dataclasses import dataclass
from datetime import datetime
from typing import Protocol
from uuid import UUID

from ingestion.domain.edition import Edition
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchState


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

    def work_next(self, now: datetime, work: Callable[[IngestionBatch], IngestionBatch]) -> IngestionBatch | None:
        """Hold the next PENDING Ingestion Batch due at ``now``, with no ``next_attempt_at`` or one not after
        ``now``, that no other caller holds, by StatsBomb Match and then by id; pass it to ``work``, keep the batch
        ``work`` returns in its place, its state, attempts, reason and next attempt, all in one transaction, and
        return it. Return ``None`` without calling ``work`` when no batch is due and free.

        If ``work`` raises, the batch stays as it was, it is freed and the error goes through. A holder that dies
        frees the batch."""
