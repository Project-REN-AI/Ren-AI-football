# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence

from fastapi.testclient import TestClient

from ingestion.domain.edition import Edition
from support.app import ingestion_app, ingestion_management_app
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.ingestion_batches import COMMIT


class ServiceUnderTest:
    """The service over Fakes, as the Teste de Aceitação drives it: an Open Data and an Ingestion Batch queue that
    outlive each restart with a new configuration, which starts at ``COMMIT`` with no Edition."""

    def __init__(self) -> None:
        self.open_data = FakeOpenDataSource()
        self._batches = FakeIngestionBatchQueue()
        self._commit = COMMIT
        self._editions: tuple[Edition, ...] = ()

    def configure(self, *, commit: str | None = None, editions: Sequence[tuple[int, int]] | None = None) -> None:
        if commit is not None:
            self._commit = commit
        if editions is not None:
            self._editions = tuple(Edition(competition, season) for competition, season in editions)

    def api(self) -> TestClient:
        return TestClient(ingestion_app(batches=self._batches))

    def management(self) -> TestClient:
        return TestClient(
            ingestion_management_app(self.open_data, self._batches, commit=self._commit, editions=self._editions)
        )
