# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from ingestion.domain.raw_object_store import RawObjectNotFoundError, RawObjectUnavailableError
from ingestion.domain.raw_record import RawObject


class FakeRawObjectStore:
    """In-memory RawObjectStore; ``available`` False fails every put and get."""

    def __init__(self, *, available: bool = True) -> None:
        self._objects: dict[str, bytes] = {}
        self.available = available

    def put(self, content: bytes) -> RawObject:
        self._require_available()
        kept = RawObject.of(content)
        self._objects[kept.key] = content
        return kept

    def get(self, key: str) -> bytes:
        self._require_available()
        if key not in self._objects:
            raise RawObjectNotFoundError(f"No object is kept under {key}.")
        return self._objects[key]

    def _require_available(self) -> None:
        if not self.available:
            raise RawObjectUnavailableError("The fake object store is unavailable.")
