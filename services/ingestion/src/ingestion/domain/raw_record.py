# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import hashlib
from dataclasses import dataclass
from uuid import NAMESPACE_URL, UUID, uuid5

from ingestion.domain.error import DomainError, ProblemCode
from ingestion.domain.open_data_schema import SchemaValidation
from ingestion.domain.open_data_source import OpenDataFile

RAW_RECORD_NOT_FOUND = ProblemCode("ingestion.raw-record-not-found")
STATSBOMB = "statsbomb"


@dataclass(frozen=True)
class RawObject:
    """Bytes kept in the object store under ``key``, the hex SHA-256 of the bytes, with their ``size``."""

    key: str
    sha256: str
    size: int

    @classmethod
    def of(cls, content: bytes) -> "RawObject":
        sha256 = hashlib.sha256(content).hexdigest()
        return cls(sha256, sha256, len(content))


@dataclass(frozen=True)
class RawRecordKey:
    """The identity of a Raw Record: its Source and the file of the Source it keeps, by kind and ids."""

    source: str
    file: OpenDataFile

    @property
    def id(self) -> UUID:
        """The id of the Raw Record, the same for the same identity in every run of the service."""
        ids = "/".join(str(source_id) for source_id in self.file.ids)
        return uuid5(NAMESPACE_URL, f"ren-football:raw-record:{self.source}:{self.file.kind}:{ids}")


@dataclass(frozen=True)
class RawRecordVersion:
    """One content of a Raw Record: its ``number``, from 1, the commit of the Open Data it first came from, the
    object that keeps its bytes and the verdict of the schema of its kind on them."""

    number: int
    commit: str
    object: RawObject
    validation: SchemaValidation


@dataclass(frozen=True)
class RawRecord:
    """A file of a Source kept exactly as it came, with its latest version."""

    key: RawRecordKey
    latest: RawRecordVersion

    @property
    def id(self) -> UUID:
        return self.key.id


class RawRecordNotFoundError(DomainError):
    def __init__(self, record_id: UUID, version: int | None = None) -> None:
        detail = f"No Raw Record has the id {record_id}."
        if version is not None:
            detail = f"The Raw Record {record_id} has no version {version}."
        super().__init__(RAW_RECORD_NOT_FOUND, detail)
