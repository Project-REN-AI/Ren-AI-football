# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
import threading
import time
from datetime import timedelta

from ingestion.adapters.ingestion_metrics import BATCH_STATE, IngestionMetrics
from ingestion.domain.batch_ingestion import BatchIngestion

IDLE_PAUSE = timedelta(seconds=1)
THREAD_PREFIX = "ingestion-worker-"

_logger = logging.getLogger(__name__)


class IngestionWorkers:
    """``count`` threads, named ``ingestion-worker-<n>``, that ingest one Ingestion Batch after another with
    ``ingestion`` from ``start`` until ``stop``, pausing ``idle_pause`` when no batch is due and after a failed
    attempt. Each batch worked or failed is timed in ``metrics`` and logged; a failure never ends a thread."""

    def __init__(
        self, ingestion: BatchIngestion, count: int, metrics: IngestionMetrics, idle_pause: timedelta = IDLE_PAUSE
    ) -> None:
        if count < 1:
            raise ValueError(f"count must be at least 1, got {count}")
        self._ingestion = ingestion
        self._metrics = metrics
        self._idle_pause = idle_pause.total_seconds()
        self._stopped = threading.Event()
        self._threads = [
            threading.Thread(target=self._work, name=f"{THREAD_PREFIX}{number}", daemon=True)
            for number in range(1, count + 1)
        ]

    def start(self) -> None:
        for thread in self._threads:
            thread.start()

    def stop(self) -> None:
        """Ask every thread to stop after the batch it holds and wait for them to end."""
        self._stopped.set()
        for thread in self._threads:
            if thread.is_alive():
                thread.join()

    def _work(self) -> None:
        while not self._stopped.is_set():
            if not self._work_once():
                self._stopped.wait(self._idle_pause)

    def _work_once(self) -> bool:
        started = time.monotonic()
        try:
            batch = self._ingestion.ingest_next()
        except Exception as error:
            self._metrics.batch_failed(time.monotonic() - started, error)
            _logger.exception("ingestion batch failed")
            return False
        if batch is None:
            return False
        self._metrics.batch_worked(time.monotonic() - started, batch)
        _logger.info(
            "ingestion batch worked",
            extra={
                "ingestion.batch.id": str(batch.id),
                "ingestion.batch.match": batch.match,
                BATCH_STATE: batch.state.value,
            },
        )
        return True
