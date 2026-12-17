# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence

from fastapi.testclient import TestClient

from ingestion.domain.edition import Edition
from support.app import ingestion_app, ingestion_management_app
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT


class ServiceUnderTest:
    """The service over Fakes, as the Teste de Aceitação drives it: an Open Data, an Ingestion Batch queue and the
    stores of the Raw Records that outlive each restart with a new configuration, which starts at ``COMMIT`` with no
    Edition."""

    def __init__(self) -> None:
        self.open_data = FakeOpenDataSource()
        self._batches = FakeIngestionBatchQueue()
        self._raw_records = FakeRawRecordStore()
        self._raw_objects = FakeRawObjectStore()
        self._commit = COMMIT
        self._editions: tuple[Edition, ...] = ()

    def configure(self, *, commit: str | None = None, editions: Sequence[tuple[int, int]] | None = None) -> None:
        if commit is not None:
            self._commit = commit
        if editions is not None:
            self._editions = tuple(Edition(competition, season) for competition, season in editions)

    def api(self) -> TestClient:
        return TestClient(
            ingestion_app(batches=self._batches, raw_records=self._raw_records, raw_objects=self._raw_objects)
        )

    def management(self) -> TestClient:
        return TestClient(
            ingestion_management_app(
                self.open_data,
                self._batches,
                commit=self._commit,
                editions=self._editions,
                raw_records=self._raw_records,
                raw_objects=self._raw_objects,
            )
        )
