# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from typing import Annotated

from fastapi import APIRouter, Query, status
from fastapi.exceptions import RequestValidationError

from ingestion.api.models import INT64_MAX, CamelModel
from ingestion.api.problem import DependencyUnavailableError
from ingestion.domain.edition import Edition
from ingestion.domain.edition_planning import EditionPlan, EditionPlanning, Planning
from ingestion.domain.open_data_source import OpenDataUnavailableError
from ingestion.domain.raw_object_store import RawObjectUnavailableError


class EditionPlanResponse(CamelModel):
    competition: int
    season: int
    created: int
    existing: int

    @classmethod
    def of(cls, plan: EditionPlan) -> "EditionPlanResponse":
        return cls(
            competition=plan.edition.competition,
            season=plan.edition.season,
            created=plan.created,
            existing=plan.existing,
        )


class PlanningResponse(CamelModel):
    commit: str
    created: int
    existing: int
    editions: list[EditionPlanResponse]

    @classmethod
    def of(cls, planning: Planning) -> "PlanningResponse":
        return cls(
            commit=planning.commit,
            created=planning.created,
            existing=planning.existing,
            editions=[EditionPlanResponse.of(plan) for plan in planning.editions],
        )


def plans_router(planning: EditionPlanning) -> APIRouter:
    """The management route that plans the Ingestion Batches with ``planning``, as ``contracts/ingestion/openapi.yaml``
    defines it."""
    router = APIRouter()

    @router.post("/plans", status_code=status.HTTP_202_ACCEPTED)
    def plan(
        competition: Annotated[int | None, Query(ge=0, le=INT64_MAX)] = None,
        season: Annotated[int | None, Query(ge=0, le=INT64_MAX)] = None,
    ) -> PlanningResponse:
        try:
            return PlanningResponse.of(planning.plan(_edition(competition, season)))
        except (OpenDataUnavailableError, RawObjectUnavailableError) as error:
            raise DependencyUnavailableError(str(error)) from error

    return router


def _edition(competition: int | None, season: int | None) -> Edition | None:
    if competition is not None and season is not None:
        return Edition(competition, season)
    if competition is None and season is None:
        return None
    missing = "season" if season is None else "competition"
    raise RequestValidationError(
        [{"type": "missing", "loc": ("query", missing), "msg": "Field required with competition and season together"}]
    )
