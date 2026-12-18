# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Mapping
from typing import Any
from uuid import UUID

from pymongo import ASCENDING, DESCENDING, MongoClient, ReturnDocument
from pymongo.collection import Collection
from pymongo.errors import DuplicateKeyError, PyMongoError

from ingestion.domain.open_data_schema import SchemaValidation
from ingestion.domain.open_data_source import OpenDataFile, OpenDataFileKind
from ingestion.domain.raw_record import RawObject, RawRecord, RawRecordKey, RawRecordNotFoundError, RawRecordVersion
from ingestion.domain.raw_record_store import RawRecordFilter, RawRecordPage, RawRecordVersionPage

_DEFAULT_DATABASE = "ingestion"
_READY_TIMEOUT_MILLISECONDS = 2000
_RECORD_ORDER = [("kind", ASCENDING), ("competition", ASCENDING), ("season", ASCENDING), ("match", ASCENDING)]

Document = Mapping[str, Any]


class MongoRawRecordStore:
    """RawRecordStore over the ``raw_records`` and ``raw_record_versions`` collections of the MongoDB database the
    ``url`` names, ``ingestion`` when it names none. ``create_indexes`` creates the unique indexes the versions
    rely on."""

    def __init__(self, url: str) -> None:
        self._client: MongoClient[Document] = MongoClient(
            url, serverSelectionTimeoutMS=_READY_TIMEOUT_MILLISECONDS, uuidRepresentation="standard"
        )
        database = self._client.get_default_database(_DEFAULT_DATABASE)
        self._records: Collection[Document] = database["raw_records"]
        self._versions: Collection[Document] = database["raw_record_versions"]

    def create_indexes(self) -> None:
        self._versions.create_index([("record", ASCENDING), ("number", ASCENDING)], unique=True)
        self._versions.create_index([("record", ASCENDING), ("sha256", ASCENDING)], unique=True)
        self._records.create_index(_RECORD_ORDER)

    def keep(self, key: RawRecordKey, commit: str, kept: RawObject, validation: SchemaValidation) -> RawRecordVersion:
        record = str(key.id)
        version = self._keep_version(record, commit, kept, validation)
        self._records.update_one({"_id": record}, {"$setOnInsert": _key_document(key)}, upsert=True)
        self._records.update_one(
            {"_id": record, "latest.number": {"$not": {"$gt": version.number}}},
            {"$set": {"latest": _version_document(version)}},
        )
        return version

    def list(self, record_filter: RawRecordFilter, offset: int, limit: int) -> RawRecordPage:
        query = _record_query(record_filter)
        documents = self._records.find(query, sort=[*_RECORD_ORDER, ("_id", ASCENDING)], skip=offset, limit=limit)
        return RawRecordPage([_record(document) for document in documents], self._records.count_documents(query))

    def versions(self, record_id: UUID, offset: int, limit: int) -> RawRecordVersionPage:
        query = {"record": str(record_id)}
        total = self._versions.count_documents(query)
        if total == 0:
            raise RawRecordNotFoundError(record_id)
        documents = self._versions.find(query, sort=[("number", ASCENDING)], skip=offset, limit=limit)
        return RawRecordVersionPage([_version(document) for document in documents], total)

    def version(self, record_id: UUID, number: int) -> RawRecordVersion:
        document = self._versions.find_one({"record": str(record_id), "number": number})
        if document is not None:
            return _version(document)
        if self._versions.find_one({"record": str(record_id)}) is None:
            raise RawRecordNotFoundError(record_id)
        raise RawRecordNotFoundError(record_id, number)

    def ready(self) -> bool:
        try:
            self._client.admin.command("ping")
        except PyMongoError:
            return False
        return True

    def _keep_version(
        self, record: str, commit: str, kept: RawObject, validation: SchemaValidation
    ) -> RawRecordVersion:
        while True:
            existing = self._versions.find_one_and_update(
                {"record": record, "sha256": kept.sha256},
                {"$set": {"validation": _validation_document(validation)}},
                return_document=ReturnDocument.AFTER,
            )
            if existing is not None:
                return _version(existing)
            last = self._versions.find_one({"record": record}, sort=[("number", DESCENDING)])
            version = RawRecordVersion(1 if last is None else last["number"] + 1, commit, kept, validation)
            try:
                self._versions.insert_one({"record": record, **_version_document(version)})
            except DuplicateKeyError:
                continue
            return version


def _key_document(key: RawRecordKey) -> dict[str, object]:
    file = key.file
    document: dict[str, object] = {"source": key.source, "kind": file.kind.value, "ids": list(file.ids)}
    if file.edition is not None:
        document |= {"competition": file.edition.competition, "season": file.edition.season}
    if file.match is not None:
        document["match"] = file.match
    return document


def _version_document(version: RawRecordVersion) -> dict[str, object]:
    return {
        "number": version.number,
        "commit": version.commit,
        "sha256": version.object.sha256,
        "size": version.object.size,
        "object": version.object.key,
        "validation": _validation_document(version.validation),
    }


def _validation_document(validation: SchemaValidation) -> dict[str, object]:
    return {"passed": validation.passed, "error": validation.error}


def _record_query(record_filter: RawRecordFilter) -> dict[str, object]:
    query: dict[str, object] = {"latest": {"$exists": True}}
    if record_filter.match is not None:
        query["match"] = record_filter.match
    if record_filter.kind is not None:
        query["kind"] = record_filter.kind.value
    return query


def _record(document: Document) -> RawRecord:
    file = OpenDataFile(OpenDataFileKind(document["kind"]), tuple(document["ids"]))
    return RawRecord(RawRecordKey(document["source"], file), _version(document["latest"]))


def _version(document: Document) -> RawRecordVersion:
    return RawRecordVersion(
        document["number"],
        document["commit"],
        RawObject(document["object"], document["sha256"], document["size"]),
        SchemaValidation(document["validation"]["error"]),
    )
