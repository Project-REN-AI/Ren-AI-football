# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import datetime
from uuid import UUID

from ingestion.domain.edition import Edition
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchState

COMMIT = "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb"
NEXT_COMMIT = "a" * 40
WORLD_CUP_2022 = Edition(competition=43, season=106)
EURO_2024 = Edition(competition=55, season=282)


def ingestion_batch(
    number: int,
    *,
    match: int | None = None,
    edition: Edition = WORLD_CUP_2022,
    commit: str = COMMIT,
    state: IngestionBatchState = IngestionBatchState.PENDING,
    attempts: int = 0,
    reason: str | None = None,
    next_attempt_at: datetime | None = None,
) -> IngestionBatch:
    """An Ingestion Batch whose id ends in ``number``, at ``COMMIT`` and of Match ``number`` unless given."""
    return IngestionBatch(
        id=UUID(int=number),
        match=number if match is None else match,
        edition=edition,
        commit=commit,
        state=state,
        attempts=attempts,
        reason=reason,
        next_attempt_at=next_attempt_at,
    )
