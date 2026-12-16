# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import UTC, datetime
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Path, Query
from pydantic import BaseModel, ConfigDict, PlainSerializer
from pydantic.alias_generators import to_camel

from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter, IngestionBatchQueue

DEFAULT_LIMIT = 50
MAX_LIMIT = 200

Instant = Annotated[
    datetime,
    PlainSerializer(lambda instant: instant.astimezone(UTC).isoformat().replace("+00:00", "Z"), return_type=str),
]


class _CamelModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)


class IngestionBatchResponse(_CamelModel):
    id: UUID
    match: int
    competition: int
    season: int
    commit: str
    state: IngestionBatchState
    attempts: int
    reason: str | None = None
    next_attempt_at: Instant | None = None

    @classmethod
    def of(cls, batch: IngestionBatch) -> "IngestionBatchResponse":
        return cls(
            id=batch.id,
            match=batch.match,
            competition=batch.edition.competition,
            season=batch.edition.season,
            commit=batch.commit,
            state=batch.state,
            attempts=batch.attempts,
            reason=batch.reason,
            next_attempt_at=batch.next_attempt_at,
        )


class IngestionBatchPageResponse(_CamelModel):
    items: list[IngestionBatchResponse]
    offset: int
    limit: int
    total: int


def batches_router(batches: IngestionBatchQueue) -> APIRouter:
    """The read routes of the Ingestion Batches kept by ``batches``, as ``contracts/ingestion/openapi.yaml`` defines
    them."""
    router = APIRouter()

    @router.get("/batches", response_model_exclude_none=True)
    def list_batches(
        competition: Annotated[int | None, Query(ge=0)] = None,
        season: Annotated[int | None, Query(ge=0)] = None,
        state: IngestionBatchState | None = None,
        offset: Annotated[int, Query(ge=0)] = 0,
        limit: Annotated[int, Query(ge=1, le=MAX_LIMIT)] = DEFAULT_LIMIT,
    ) -> IngestionBatchPageResponse:
        page = batches.list(IngestionBatchFilter(competition, season, state), offset, limit)
        return IngestionBatchPageResponse(
            items=[IngestionBatchResponse.of(batch) for batch in page.items],
            offset=offset,
            limit=limit,
            total=page.total,
        )

    @router.get("/batches/{id}", response_model_exclude_none=True)
    def get_batch(batch_id: Annotated[UUID, Path(alias="id")]) -> IngestionBatchResponse:
        return IngestionBatchResponse.of(batches.get(batch_id))

    return router
