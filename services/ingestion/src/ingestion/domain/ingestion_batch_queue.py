# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from dataclasses import dataclass
from typing import Protocol
from uuid import UUID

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
