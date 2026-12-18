# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable
from dataclasses import dataclass

import pytest

from ingestion.domain.event_publisher import EventPublisher, EventPublisherUnavailableError
from ingestion.domain.ingestion_batch_queue import OutboxEvent
from support.fake_event_publisher import PublishedMessage
from support.ingestion_batches import COMMIT, NEXT_COMMIT, RAW_RECORDS, ingestion_batch

TRACE_CONTEXT = {"traceparent": "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01", "tracestate": "ren=1"}


@dataclass(frozen=True)
class PublisherUnderTest:
    """``publisher`` and ``read``, which returns the first ``count`` messages it published, as the broker keeps
    them."""

    publisher: EventPublisher
    read: Callable[[int], list[PublishedMessage]]


def outbox_event(position: int, number: int, match: int, commit: str = COMMIT) -> OutboxEvent:
    """The event, at ``position`` of the outbox, of the Ingestion Batch ``number`` of ``match`` once ingested."""
    return OutboxEvent(position, ingestion_batch(number, match=match, commit=commit).ingest(RAW_RECORDS), TRACE_CONTEXT)


class EventPublisherContract:
    """Behaviour every EventPublisher keeps; a subclass named ``Test*`` provides the ``publishing`` fixture, a
    PublisherUnderTest over a broker with nothing published yet, and ``unreachable_publisher``, an EventPublisher
    whose broker does not answer."""

    def test_publishes_each_event_keyed_by_its_match_with_its_trace_context_in_order(
        self, publishing: PublisherUnderTest
    ) -> None:
        events = [outbox_event(1, 1, 10), outbox_event(2, 2, 20), outbox_event(3, 3, 10, NEXT_COMMIT)]

        publishing.publisher.publish(events)

        messages = publishing.read(3)
        assert [message for message in messages if message.key == b"10"] == [
            PublishedMessage.of(events[0]),
            PublishedMessage.of(events[2]),
        ]
        assert [message for message in messages if message.key == b"20"] == [PublishedMessage.of(events[1])]

    def test_publishing_no_event_publishes_nothing(self, publishing: PublisherUnderTest) -> None:
        publishing.publisher.publish([])
        event = outbox_event(1, 1, 10)
        publishing.publisher.publish([event])

        assert publishing.read(1) == [PublishedMessage.of(event)]

    def test_refuses_to_publish_while_the_broker_is_unreachable(self, unreachable_publisher: EventPublisher) -> None:
        with pytest.raises(EventPublisherUnavailableError):
            unreachable_publisher.publish([outbox_event(1, 1, 10)])
