# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Path, Query, Response

from ingestion.api.batches import DEFAULT_LIMIT, MAX_LIMIT
from ingestion.api.models import INT64_MAX, CamelModel
from ingestion.api.problem import DependencyUnavailableError
from ingestion.domain.open_data_source import OpenDataFileKind
from ingestion.domain.raw_object_store import RawObjectUnavailableError
from ingestion.domain.raw_record import RawRecord, RawRecordVersion
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.domain.raw_record_store import RawRecordFilter, RawRecordStore

_CONTENT_MEDIA_TYPE = "application/json"

RawRecordId = Annotated[UUID, Path(alias="id")]


class SchemaValidationResponse(CamelModel):
    passed: bool
    error: str | None = None


class RawRecordVersionResponse(CamelModel):
    version: int
    commit: str
    sha256: str
    size: int
    validation: SchemaValidationResponse

    @classmethod
    def of(cls, version: RawRecordVersion) -> "RawRecordVersionResponse":
        return cls(
            version=version.number,
            commit=version.commit,
            sha256=version.object.sha256,
            size=version.object.size,
            validation=SchemaValidationResponse(passed=version.validation.passed, error=version.validation.error),
        )


class RawRecordResponse(CamelModel):
    id: UUID
    source: str
    kind: OpenDataFileKind
    competition: int | None = None
    season: int | None = None
    match: int | None = None
    latest: RawRecordVersionResponse

    @classmethod
    def of(cls, record: RawRecord) -> "RawRecordResponse":
        file = record.key.file
        edition = file.edition
        return cls(
            id=record.id,
            source=record.key.source,
            kind=file.kind,
            competition=None if edition is None else edition.competition,
            season=None if edition is None else edition.season,
            match=file.match,
            latest=RawRecordVersionResponse.of(record.latest),
        )


class RawRecordPageResponse(CamelModel):
    items: list[RawRecordResponse]
    offset: int
    limit: int
    total: int


class RawRecordVersionPageResponse(CamelModel):
    items: list[RawRecordVersionResponse]
    offset: int
    limit: int
    total: int


def raw_records_router(records: RawRecordStore, keeping: RawRecordKeeping) -> APIRouter:
    """The read routes of the Raw Records kept by ``records``, with their content read through ``keeping``, as
    ``contracts/ingestion/openapi.yaml`` defines them."""
    router = APIRouter()

    @router.get("/raw-records", response_model_exclude_none=True)
    def list_raw_records(
        match: Annotated[int | None, Query(ge=0, le=INT64_MAX)] = None,
        kind: OpenDataFileKind | None = None,
        offset: Annotated[int, Query(ge=0, le=INT64_MAX)] = 0,
        limit: Annotated[int, Query(ge=1, le=MAX_LIMIT)] = DEFAULT_LIMIT,
    ) -> RawRecordPageResponse:
        page = records.list(RawRecordFilter(match, kind), offset, limit)
        return RawRecordPageResponse(
            items=[RawRecordResponse.of(record) for record in page.items], offset=offset, limit=limit, total=page.total
        )

    @router.get("/raw-records/{id}/versions", response_model_exclude_none=True)
    def list_raw_record_versions(
        record_id: RawRecordId,
        offset: Annotated[int, Query(ge=0, le=INT64_MAX)] = 0,
        limit: Annotated[int, Query(ge=1, le=MAX_LIMIT)] = DEFAULT_LIMIT,
    ) -> RawRecordVersionPageResponse:
        page = records.versions(record_id, offset, limit)
        return RawRecordVersionPageResponse(
            items=[RawRecordVersionResponse.of(version) for version in page.items],
            offset=offset,
            limit=limit,
            total=page.total,
        )

    @router.get(
        "/raw-records/{id}/versions/{version}/content",
        response_class=Response,
        responses={200: {"content": {_CONTENT_MEDIA_TYPE: {}}}},
    )
    def get_raw_record_content(record_id: RawRecordId, version: Annotated[int, Path(ge=1, le=INT64_MAX)]) -> Response:
        try:
            content = keeping.content(record_id, version)
        except RawObjectUnavailableError as error:
            raise DependencyUnavailableError(str(error)) from error
        return Response(content, media_type=_CONTENT_MEDIA_TYPE)

    return router
