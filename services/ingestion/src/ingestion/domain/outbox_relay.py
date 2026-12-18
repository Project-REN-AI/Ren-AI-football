# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from ingestion.domain.event_publisher import EventPublisher
from ingestion.domain.ingestion_batch_queue import IngestionBatchQueue

DEFAULT_LIMIT = 100


class OutboxRelay:
    """Relays the events of the outbox of ``batches`` to ``publisher``, at most ``limit`` at a time, so each event is
    published at least once and in the order it was kept."""

    def __init__(self, batches: IngestionBatchQueue, publisher: EventPublisher, limit: int = DEFAULT_LIMIT) -> None:
        self._batches = batches
        self._publisher = publisher
        self._limit = limit

    def relay_next(self) -> int:
        """Publish the oldest events not published yet and mark them published, and return how many; return ``0``
        when none is pending or another relay holds the outbox. Let EventPublisherUnavailableError through, leaving
        every event pending."""
        return self._batches.publish_pending(self._limit, self._publisher.publish)
