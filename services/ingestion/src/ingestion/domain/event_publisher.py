# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence
from typing import Protocol

from ingestion.domain.ingestion_batch_queue import OutboxEvent


class EventPublisherUnavailableError(Exception):
    """The broker did not acknowledge every event: any of them may have been published."""


class EventPublisher(Protocol):
    """Port that publishes the events of the outbox to the broker."""

    def publish(self, events: Sequence[OutboxEvent]) -> None:
        """Publish ``events`` in order, each keyed by its StatsBomb Match and with its trace context, and return once
        the broker acknowledged every one; raise EventPublisherUnavailableError if it did not."""
