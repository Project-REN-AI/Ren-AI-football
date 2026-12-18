# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from dataclasses import replace
from uuid import UUID

from ingestion.domain.open_data_schema import SchemaValidation
from ingestion.domain.raw_record import RawObject, RawRecord, RawRecordKey, RawRecordNotFoundError, RawRecordVersion
from ingestion.domain.raw_record_store import RawRecordFilter, RawRecordPage, RawRecordVersionPage


class FakeRawRecordStore:
    """In-memory RawRecordStore; ``reachable`` says what ``ready`` answers."""

    def __init__(self, *, reachable: bool = True) -> None:
        self._keys: dict[UUID, RawRecordKey] = {}
        self._versions: dict[UUID, list[RawRecordVersion]] = {}
        self.reachable = reachable

    def keep(self, key: RawRecordKey, commit: str, kept: RawObject, validation: SchemaValidation) -> RawRecordVersion:
        versions = self._versions.setdefault(key.id, [])
        self._keys[key.id] = key
        for index, version in enumerate(versions):
            if version.object.sha256 == kept.sha256:
                versions[index] = replace(version, validation=validation)
                return versions[index]
        version = RawRecordVersion(len(versions) + 1, commit, kept, validation)
        versions.append(version)
        return version

    def list(self, record_filter: RawRecordFilter, offset: int, limit: int) -> RawRecordPage:
        kept = sorted(
            (
                RawRecord(key, self._versions[record_id][-1])
                for record_id, key in self._keys.items()
                if _keeps(record_filter, key)
            ),
            key=_order,
        )
        return RawRecordPage(kept[offset : offset + limit], len(kept))

    def versions(self, record_id: UUID, offset: int, limit: int) -> RawRecordVersionPage:
        if record_id not in self._versions:
            raise RawRecordNotFoundError(record_id)
        versions = self._versions[record_id]
        return RawRecordVersionPage(versions[offset : offset + limit], len(versions))

    def version(self, record_id: UUID, number: int) -> RawRecordVersion:
        versions = self._versions.get(record_id, [])
        if record_id not in self._versions or not 1 <= number <= len(versions):
            raise RawRecordNotFoundError(record_id, number if record_id in self._versions else None)
        return versions[number - 1]

    def ready(self) -> bool:
        return self.reachable


def _keeps(record_filter: RawRecordFilter, key: RawRecordKey) -> bool:
    return record_filter.match in (None, key.file.match) and record_filter.kind in (None, key.file.kind)


def _order(record: RawRecord) -> tuple[str, int, int, int]:
    file = record.key.file
    edition = file.edition
    return (
        file.kind.value,
        -1 if edition is None else edition.competition,
        -1 if edition is None else edition.season,
        -1 if file.match is None else file.match,
    )
