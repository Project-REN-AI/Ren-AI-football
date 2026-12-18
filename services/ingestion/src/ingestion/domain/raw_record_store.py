# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from dataclasses import dataclass
from typing import Protocol
from uuid import UUID

from ingestion.domain.open_data_schema import SchemaValidation
from ingestion.domain.open_data_source import OpenDataFileKind
from ingestion.domain.raw_record import RawObject, RawRecord, RawRecordKey, RawRecordVersion


@dataclass(frozen=True)
class RawRecordFilter:
    """Keeps the Raw Records that match every field given; ``None`` keeps any value."""

    match: int | None = None
    kind: OpenDataFileKind | None = None


@dataclass(frozen=True)
class RawRecordPage:
    items: list[RawRecord]
    total: int


@dataclass(frozen=True)
class RawRecordVersionPage:
    items: list[RawRecordVersion]
    total: int


class RawRecordStore(Protocol):
    """Port that keeps the metadata of the Raw Records and of their versions."""

    def keep(self, key: RawRecordKey, commit: str, kept: RawObject, validation: SchemaValidation) -> RawRecordVersion:
        """Keep ``kept`` as a version of the Raw Record of ``key``, read at ``commit`` and judged by ``validation``,
        and return that version.

        A Raw Record with no version of the SHA-256 of ``kept`` gets a new one, numbered one past its last, which
        becomes its latest; one that already has it gets nothing new and the version it has is returned, with the
        commit it first came from, judged now by ``validation``, the verdict of the schema it is held to now. Every
        earlier version stays kept."""

    def list(self, record_filter: RawRecordFilter, offset: int, limit: int) -> RawRecordPage:
        """Return at most ``limit`` of the Raw Records that ``record_filter`` keeps, ordered by kind, competition,
        season and Match, after skipping ``offset`` of them, with how many it keeps in all."""

    def versions(self, record_id: UUID, offset: int, limit: int) -> RawRecordVersionPage:
        """Return at most ``limit`` of the versions of the Raw Record ``record_id``, from the first, after skipping
        ``offset`` of them, with how many it has; raise RawRecordNotFoundError if no Raw Record has the id."""

    def version(self, record_id: UUID, number: int) -> RawRecordVersion:
        """Return the version ``number`` of the Raw Record ``record_id``; raise RawRecordNotFoundError if no Raw
        Record has the id or it has no such version."""
