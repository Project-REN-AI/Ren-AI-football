# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from uuid import UUID

from ingestion.domain.open_data_source import OpenDataFile
from ingestion.domain.raw_object_store import RawObjectStore
from ingestion.domain.raw_record import STATSBOMB, RawRecordKey, RawRecordVersion
from ingestion.domain.raw_record_store import RawRecordStore


class RawRecordKeeping:
    """Keeps the files of the StatsBomb Open Data as Raw Records: the bytes in ``objects``, the metadata in
    ``records``."""

    def __init__(self, objects: RawObjectStore, records: RawRecordStore) -> None:
        self._objects = objects
        self._records = records

    def keep(self, file: OpenDataFile, commit: str, content: bytes) -> RawRecordVersion:
        """Keep ``content`` of ``file``, read at ``commit``, as a version of its Raw Record, the bytes before the
        metadata, so that a version never names an object that is not kept. Keeping the same content again keeps
        nothing new."""
        kept = self._objects.put(content)
        return self._records.keep(RawRecordKey(STATSBOMB, file), commit, kept)

    def content(self, record_id: UUID, number: int) -> bytes:
        """Return the bytes of the version ``number`` of the Raw Record ``record_id`` exactly as they came; raise
        RawRecordNotFoundError if there is no such version."""
        return self._objects.get(self._records.version(record_id, number).object.key)
