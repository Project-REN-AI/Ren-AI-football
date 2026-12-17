# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from dataclasses import dataclass, replace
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

    @classmethod
    def planned(cls, batch_id: UUID, match: int, edition: Edition, commit: str) -> "IngestionBatch":
        """A new Ingestion Batch: PENDING, without attempts."""
        return cls(batch_id, match, edition, commit, IngestionBatchState.PENDING, attempts=0)

    def ingest(self) -> "IngestionBatch":
        """The batch once every file of the Match is kept: INGESTED, with no reason nor next attempt."""
        self._require_pending("be ingested")
        return replace(self, state=IngestionBatchState.INGESTED, reason=None, next_attempt_at=None)

    def reject(self, reason: str) -> "IngestionBatch":
        """The batch once a file of the Match breaks its schema: REJECTED for ``reason``, with no next attempt."""
        self._require_pending("be rejected")
        return replace(self, state=IngestionBatchState.REJECTED, reason=reason, next_attempt_at=None)

    def retry(self, reason: str, next_attempt_at: datetime) -> "IngestionBatch":
        """The batch once an attempt fails for ``reason`` and may be tried again: still PENDING, one attempt more,
        not before ``next_attempt_at``."""
        self._require_pending("be retried")
        return replace(self, attempts=self.attempts + 1, reason=reason, next_attempt_at=next_attempt_at)

    def fail(self, reason: str) -> "IngestionBatch":
        """The batch once its last attempt fails for ``reason``: FAILED, one attempt more, with no next attempt."""
        self._require_pending("fail")
        return replace(
            self, state=IngestionBatchState.FAILED, attempts=self.attempts + 1, reason=reason, next_attempt_at=None
        )

    def _require_pending(self, transition: str) -> None:
        if self.state is not IngestionBatchState.PENDING:
            raise IngestionBatchTransitionError(f"An Ingestion Batch {self.state} cannot {transition}.")


class IngestionBatchTransitionError(ValueError):
    """The Ingestion Batch is in a state the transition does not leave from: only a PENDING batch moves on."""


class IngestionBatchNotFoundError(DomainError):
    def __init__(self, batch_id: UUID) -> None:
        super().__init__(BATCH_NOT_FOUND, f"No Ingestion Batch has the id {batch_id}.")
