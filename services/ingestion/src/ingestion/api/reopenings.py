# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Path, Query

from ingestion.api.batches import IngestionBatchResponse
from ingestion.api.models import CamelModel
from ingestion.domain.ingestion_batch import IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchQueue


class ReopeningResponse(CamelModel):
    state: IngestionBatchState
    reopened: int


def reopenings_router(batches: IngestionBatchQueue) -> APIRouter:
    """The management routes that reopen the Ingestion Batches kept by ``batches``, one or every batch of a state,
    as ``contracts/ingestion/openapi.yaml`` defines them."""
    router = APIRouter()

    @router.post("/batches/{id}/reopening", response_model_exclude_none=True)
    def reopen_batch(batch_id: Annotated[UUID, Path(alias="id")]) -> IngestionBatchResponse:
        return IngestionBatchResponse.of(batches.reopen(batch_id))

    @router.post("/reopenings")
    def reopen_batches(state: Annotated[IngestionBatchState, Query()]) -> ReopeningResponse:
        return ReopeningResponse(state=state, reopened=batches.reopen_all(state))

    return router
