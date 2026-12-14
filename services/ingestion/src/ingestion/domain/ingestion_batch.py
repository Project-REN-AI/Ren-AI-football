# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from dataclasses import dataclass
from datetime import datetime
from enum import StrEnum
from uuid import UUID

from ingestion.domain.edition import Edition
from ingestion.domain.error import DomainError, ProblemCode

BATCH_NOT_FOUND = ProblemCode("ingestion.batch-not-found")


class IngestionBatchState(StrEnum):
    PENDING = "PENDING"
    INGESTED = "INGESTED"
    REJECTED = "REJECTED"
    FAILED = "FAILED"


@dataclass(frozen=True)
class IngestionBatch:
    """The ingestion of one StatsBomb Match, by its id in StatsBomb, at one commit of the Open Data."""

    id: UUID
    match: int
    edition: Edition
    commit: str
    state: IngestionBatchState
    attempts: int
    reason: str | None = None
    next_attempt_at: datetime | None = None


class IngestionBatchNotFoundError(DomainError):
    def __init__(self, batch_id: UUID) -> None:
        super().__init__(BATCH_NOT_FOUND, f"No Ingestion Batch has the id {batch_id}.")
