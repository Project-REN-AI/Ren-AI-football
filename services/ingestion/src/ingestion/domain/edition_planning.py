# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
from collections.abc import Sequence
from dataclasses import dataclass

from ingestion.domain.edition import Edition
from ingestion.domain.error import DomainError, ProblemCode
from ingestion.domain.ingestion_batch_queue import IngestionBatchQueue
from ingestion.domain.open_data_source import OpenDataFile, OpenDataSource

UNKNOWN_EDITION = ProblemCode("ingestion.unknown-edition")


class UnknownEditionError(DomainError):
    def __init__(self, edition: Edition) -> None:
        super().__init__(
            UNKNOWN_EDITION,
            f"The service does not ingest competition {edition.competition} season {edition.season}.",
        )


class MalformedMatchesFileError(ValueError):
    """The matches file of an Edition is not a list of Matches, each with an integer ``match_id``."""


@dataclass(frozen=True)
class EditionPlan:
    """What planning ``edition`` did: how many Ingestion Batches it created and how many already existed."""

    edition: Edition
    created: int
    existing: int


@dataclass(frozen=True)
class Planning:
    """What one planning did at ``commit``, Edition by Edition."""

    commit: str
    editions: tuple[EditionPlan, ...]

    @property
    def created(self) -> int:
        return sum(plan.created for plan in self.editions)

    @property
    def existing(self) -> int:
        return sum(plan.existing for plan in self.editions)


class EditionPlanning:
    """Plans the Ingestion Batches of the ``editions`` the service ingests, one per Match of the Edition at the Open
    Data ``commit``, reading the matches of each Edition from ``source`` and keeping the batches in ``batches``."""

    def __init__(
        self, commit: str, editions: Sequence[Edition], source: OpenDataSource, batches: IngestionBatchQueue
    ) -> None:
        self._commit = commit
        self._editions = tuple(editions)
        self._source = source
        self._batches = batches

    def plan(self, edition: Edition | None = None) -> Planning:
        """Plan ``edition``, or every Edition the service ingests when it is ``None``. Planning again at the same
        commit creates no Ingestion Batch for a Match that already has one there.

        Raise UnknownEditionError if the service does not ingest ``edition``, before reading anything; let
        OpenDataFileMissingError, OpenDataUnavailableError and MalformedMatchesFileError through, keeping the
        batches of the Editions planned before."""
        if edition is not None and edition not in self._editions:
            raise UnknownEditionError(edition)
        editions = self._editions if edition is None else (edition,)
        return Planning(self._commit, tuple(self._plan_edition(planned) for planned in editions))

    def _plan_edition(self, edition: Edition) -> EditionPlan:
        matches = _match_ids(self._source.read(self._commit, OpenDataFile.matches(edition)))
        created = self._batches.plan(edition, self._commit, matches)
        return EditionPlan(edition, created, len(matches) - created)


def _match_ids(content: bytes) -> list[int]:
    try:
        listed = json.loads(content)
    except ValueError as error:
        raise MalformedMatchesFileError(f"the matches file is not JSON: {error}") from error
    if not isinstance(listed, list):
        raise MalformedMatchesFileError("the matches file is not a list")
    ids: dict[int, None] = {}
    for entry in listed:
        match entry:
            case {"match_id": int(match_id)} if not isinstance(match_id, bool):
                ids[match_id] = None
            case _:
                raise MalformedMatchesFileError(f"a Match of the matches file has no integer match_id: {entry!r}")
    return list(ids)
