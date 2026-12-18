# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
import time
from datetime import timedelta
from uuid import uuid4

from confluent_kafka import Consumer, KafkaException, Message
from confluent_kafka.admin import AdminClient

from support.fake_event_publisher import PublishedMessage

_logger = logging.getLogger(__name__)


def broker_answers(bootstrap_servers: str) -> bool:
    """Whether the Kafka at ``bootstrap_servers`` answers a metadata request within a second."""
    try:
        AdminClient({"bootstrap.servers": bootstrap_servers, "log_level": 0}).list_topics(timeout=1)
    except KafkaException:
        return False
    return True


def read_topic(bootstrap_servers: str, topic: str, count: int, within: timedelta) -> list[PublishedMessage]:
    """Read ``topic`` of the Kafka at ``bootstrap_servers`` from its start until ``count`` messages arrive or
    ``within`` passes, and return the messages read, in the order of each partition."""
    consumer = Consumer(
        {
            "bootstrap.servers": bootstrap_servers,
            "group.id": f"reader-{uuid4()}",
            "auto.offset.reset": "earliest",
            "enable.auto.commit": False,
            "logger": _logger,
        }
    )
    consumer.subscribe([topic])
    deadline = time.monotonic() + within.total_seconds()
    messages: list[PublishedMessage] = []
    try:
        while len(messages) < count and time.monotonic() < deadline:
            message = consumer.poll(0.5)
            if message is None or message.error() is not None:
                continue
            messages.append(PublishedMessage(message.key() or b"", message.value() or b"", _headers(message)))
    finally:
        consumer.close()
    return messages


def _headers(message: Message) -> tuple[tuple[str, bytes], ...]:
    headers = message.headers() or []
    pairs = headers.items() if isinstance(headers, dict) else headers
    return tuple((name, value.encode() if isinstance(value, str) else value or b"") for name, value in pairs)
