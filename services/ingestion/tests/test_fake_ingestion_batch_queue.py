# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.ingestion_batch_queue_contract import IngestionBatchQueueContract, QueueHolding


class TestFakeIngestionBatchQueue(IngestionBatchQueueContract):
    @pytest.fixture
    def queue_holding(self) -> QueueHolding:
        return FakeIngestionBatchQueue
