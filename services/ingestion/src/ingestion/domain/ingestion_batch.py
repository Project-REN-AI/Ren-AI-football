# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Mapping
from dataclasses import dataclass, field, replace
from datetime import datetime
from enum import StrEnum
from types import MappingProxyType
from uuid import UUID

from ingestion.domain.edition import Edition
from ingestion.domain.error import DomainError, ProblemCode
from ingestion.domain.open_data_source import MATCH_FILE_KINDS, OpenDataFileKind
from ingestion.domain.raw_record import RawRecordVersion

BATCH_NOT_FOUND = ProblemCode("ingestion.batch-not-found")
BATCH_NOT_REOPENABLE = ProblemCode("ingestion.batch-not-reopenable")
_REQUIRED_MATCH_FILE_KINDS = frozenset({OpenDataFileKind.EVENTS, OpenDataFileKind.LINEUPS})


class IngestionBatchState(StrEnum):
    PENDING = "PENDING"
    INGESTED = "INGESTED"
    REJECTED = "REJECTED"
    FAILED = "FAILED"

    @property
    def reopenable(self) -> bool:
        """Whether a batch in this state reopens: only a FAILED or a REJECTED one does."""
        return self in (IngestionBatchState.FAILED, IngestionBatchState.REJECTED)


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

    def ingest(self, raw_records: Mapping[OpenDataFileKind, RawRecordVersion]) -> "IngestionBatchIngested":
        """The event of the batch once every file of the Match is kept, each kind as the version in ``raw_records``:
        the batch INGESTED, with no reason nor next attempt."""
        self._require_pending("be ingested")
        ingested = replace(self, state=IngestionBatchState.INGESTED, reason=None, next_attempt_at=None)
        return IngestionBatchIngested(ingested, raw_records)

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

    def reopen(self) -> "IngestionBatch":
        """The batch the maintainer reopens: PENDING again, without attempts, reason nor next attempt. Raise
        IngestionBatchNotReopenableError unless the batch is FAILED or REJECTED."""
        if not self.state.reopenable:
            raise IngestionBatchNotReopenableError(self.state, self.id)
        return replace(self, state=IngestionBatchState.PENDING, attempts=0, reason=None, next_attempt_at=None)

    def _require_pending(self, transition: str) -> None:
        if self.state is not IngestionBatchState.PENDING:
            raise IngestionBatchTransitionError(f"An Ingestion Batch {self.state} cannot {transition}.")


@dataclass(frozen=True)
class IngestionBatchIngested:
    """Event: ``batch`` kept every file of its Match, each kind as the version in ``raw_records``, which holds the
    events and the lineups and, when the Open Data has it, the 360, and no other kind."""

    batch: IngestionBatch
    raw_records: Mapping[OpenDataFileKind, RawRecordVersion] = field(hash=False)

    def __post_init__(self) -> None:
        kinds = set(self.raw_records)
        if not _REQUIRED_MATCH_FILE_KINDS <= kinds <= MATCH_FILE_KINDS:
            raise ValueError(
                f"An Ingestion Batch is ingested with the events, the lineups and at most the 360, got {sorted(kinds)}"
            )
        object.__setattr__(self, "raw_records", MappingProxyType(dict(self.raw_records)))


class IngestionBatchTransitionError(ValueError):
    """The Ingestion Batch is in a state the transition does not leave from: only a PENDING batch moves on."""


class IngestionBatchNotFoundError(DomainError):
    def __init__(self, batch_id: UUID) -> None:
        super().__init__(BATCH_NOT_FOUND, f"No Ingestion Batch has the id {batch_id}.")


class IngestionBatchNotReopenableError(DomainError):
    """The Ingestion Batch ``batch_id``, or every batch when it is ``None``, is in a ``state`` that does not reopen."""

    def __init__(self, state: IngestionBatchState, batch_id: UUID | None = None) -> None:
        subject = (
            f"The Ingestion Batches {state} do not"
            if batch_id is None
            else f"The Ingestion Batch {batch_id} is {state} and does not"
        )
        super().__init__(BATCH_NOT_REOPENABLE, f"{subject} reopen: only a FAILED or REJECTED batch reopens.")
        self.state = state
