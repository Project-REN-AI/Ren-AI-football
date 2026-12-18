# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from uuid import UUID

from ingestion.domain.open_data_schema import OpenDataSchemas
from ingestion.domain.open_data_source import OpenDataFile
from ingestion.domain.raw_object_store import RawObjectStore
from ingestion.domain.raw_record import STATSBOMB, RawRecordKey, RawRecordVersion
from ingestion.domain.raw_record_store import RawRecordStore


class RawRecordKeeping:
    """Keeps the files of the StatsBomb Open Data as Raw Records: the bytes in ``objects``, the metadata in
    ``records``, with the verdict of ``schemas`` on the bytes."""

    def __init__(self, objects: RawObjectStore, records: RawRecordStore, schemas: OpenDataSchemas) -> None:
        self._objects = objects
        self._records = records
        self._schemas = schemas

    def keep(self, file: OpenDataFile, commit: str, content: bytes) -> RawRecordVersion:
        """Keep ``content`` of ``file``, read at ``commit``, as a version of its Raw Record, the bytes before the
        metadata, so that a version never names an object that is not kept, whether the content passes the schema
        of its kind or not; the version says which. Keeping the same content again keeps nothing new."""
        validation = self._schemas.validate(file.kind, content)
        kept = self._objects.put(content)
        return self._records.keep(RawRecordKey(STATSBOMB, file), commit, kept, validation)

    def content(self, record_id: UUID, number: int) -> bytes:
        """Return the bytes of the version ``number`` of the Raw Record ``record_id`` exactly as they came; raise
        RawRecordNotFoundError if there is no such version."""
        return self._objects.get(self._records.version(record_id, number).object.key)
