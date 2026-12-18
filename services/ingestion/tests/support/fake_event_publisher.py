# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence
from dataclasses import dataclass

from ingestion.domain.event_publisher import EventPublisherUnavailableError
from ingestion.domain.ingestion_batch_queue import OutboxEvent
from ingestion.messaging.ingestion_batch_ingested_message import message_key, message_value


@dataclass(frozen=True)
class PublishedMessage:
    """A message as the broker keeps it: its key, its value and its headers, in order."""

    key: bytes
    value: bytes
    headers: tuple[tuple[str, bytes], ...]

    @classmethod
    def of(cls, outbox_event: OutboxEvent) -> "PublishedMessage":
        """The message the event of ``outbox_event`` is published as, with its trace context in the headers."""
        headers = tuple((name, value.encode()) for name, value in outbox_event.trace_context.items())
        return cls(message_key(outbox_event.event), message_value(outbox_event.event), headers)


class FakeEventPublisher:
    """In-memory EventPublisher keeping in ``messages`` what it publishes, encoded as the broker keeps it;
    ``reachable`` False fails every publication, publishing nothing, and counts it in ``refused``."""

    def __init__(self, *, reachable: bool = True) -> None:
        self.messages: list[PublishedMessage] = []
        self.refused = 0
        self.reachable = reachable

    def publish(self, events: Sequence[OutboxEvent]) -> None:
        if not self.reachable:
            self.refused += 1
            raise EventPublisherUnavailableError("The fake broker is unreachable.")
        self.messages.extend(PublishedMessage.of(outbox_event) for outbox_event in events)
