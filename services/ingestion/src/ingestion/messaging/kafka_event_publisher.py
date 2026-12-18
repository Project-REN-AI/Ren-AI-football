# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
from collections.abc import Sequence
from datetime import timedelta

from confluent_kafka import KafkaError, Message, Producer

from ingestion.domain.event_publisher import EventPublisherUnavailableError
from ingestion.domain.ingestion_batch_queue import OutboxEvent
from ingestion.messaging.ingestion_batch_ingested_message import (
    INGESTION_BATCH_INGESTED_TOPIC,
    message_key,
    message_value,
)

DEFAULT_TIMEOUT = timedelta(seconds=10)

_logger = logging.getLogger(__name__)


class KafkaEventPublisher:
    """EventPublisher to ``topic`` of the Kafka cluster at ``bootstrap_servers``, through an idempotent producer that
    waits for every in-sync replica, giving up on a batch of events not acknowledged within ``timeout``. The logs of
    the client go to the ``logging`` module. ``close`` delivers what is still queued."""

    def __init__(
        self,
        bootstrap_servers: str,
        topic: str = INGESTION_BATCH_INGESTED_TOPIC,
        timeout: timedelta = DEFAULT_TIMEOUT,
    ) -> None:
        self._topic = topic
        self._timeout = timeout.total_seconds()
        self._producer = Producer(
            {
                "bootstrap.servers": bootstrap_servers,
                "enable.idempotence": True,
                "acks": "all",
                "message.timeout.ms": int(timeout.total_seconds() * 1000),
                "logger": _logger,
            }
        )

    def publish(self, events: Sequence[OutboxEvent]) -> None:
        errors: list[KafkaError] = []

        def delivered(error: KafkaError | None, _message: Message) -> None:
            if error is not None:
                errors.append(error)

        for outbox_event in events:
            self._producer.produce(
                self._topic,
                key=message_key(outbox_event.event),
                value=message_value(outbox_event.event),
                headers=list(outbox_event.trace_context.items()),
                on_delivery=delivered,
            )
        left = self._producer.flush(self._timeout)
        if left or errors:
            unacknowledged = left + len(errors)
            self._producer.purge()
            self._producer.flush(0)
            raise EventPublisherUnavailableError(
                f"Kafka did not acknowledge {unacknowledged} of {len(events)} events, first error: {errors[:1]}"
            )

    def close(self) -> None:
        """Wait up to the timeout for the events still queued to be delivered."""
        self._producer.flush(self._timeout)
