# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import threading
from collections.abc import Iterator
from datetime import UTC, datetime, timedelta

import pytest
from support.fake_event_publisher import FakeEventPublisher
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.ingestion_batches import RAW_RECORDS, ingestion_batch
from support.polling import eventually

from ingestion.adapters.outbox_relay_loop import OutboxRelayLoop
from ingestion.domain.event_publisher import EventPublisherUnavailableError
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchIngested
from ingestion.domain.outbox_relay import OutboxRelay

NOW = datetime(2026, 12, 14, 18, 0, tzinfo=UTC)
MATCHES = range(1, 6)
PAUSE = timedelta(milliseconds=10)
WITHIN = timedelta(seconds=5)


def ingest(batch: IngestionBatch) -> IngestionBatchIngested:
    return batch.ingest(RAW_RECORDS)


def ingested_queue() -> FakeIngestionBatchQueue:
    batches = FakeIngestionBatchQueue([ingestion_batch(match) for match in MATCHES])
    for _ in MATCHES:
        batches.work_next(NOW, ingest)
    return batches


def published_matches(publisher: FakeEventPublisher) -> list[bytes]:
    return [message.key for message in publisher.messages]


def test_relays_at_most_the_limit_of_the_oldest_pending_events() -> None:
    batches, publisher = ingested_queue(), FakeEventPublisher()
    relay = OutboxRelay(batches, publisher, limit=2)

    relayed = [relay.relay_next() for _ in range(4)]

    assert relayed == [2, 2, 1, 0]
    assert published_matches(publisher) == [str(match).encode() for match in MATCHES]


def test_an_unavailable_publisher_leaves_the_events_pending() -> None:
    batches = ingested_queue()

    with pytest.raises(EventPublisherUnavailableError):
        OutboxRelay(batches, FakeEventPublisher(reachable=False)).relay_next()

    assert batches.pending_events() == len(MATCHES)


@pytest.fixture
def publisher() -> FakeEventPublisher:
    return FakeEventPublisher()


@pytest.fixture
def batches() -> FakeIngestionBatchQueue:
    return ingested_queue()


@pytest.fixture
def loop(batches: FakeIngestionBatchQueue, publisher: FakeEventPublisher) -> Iterator[OutboxRelayLoop]:
    running = OutboxRelayLoop(OutboxRelay(batches, publisher, limit=2), idle_pause=PAUSE)
    yield running
    running.stop()


def relay_threads() -> list[threading.Thread]:
    return [thread for thread in threading.enumerate() if thread.name == "outbox-relay"]


def test_the_loop_relays_every_pending_event(
    loop: OutboxRelayLoop, batches: FakeIngestionBatchQueue, publisher: FakeEventPublisher
) -> None:
    loop.start()

    eventually(lambda: batches.pending_events() == 0, within=WITHIN, every=PAUSE)

    assert published_matches(publisher) == [str(match).encode() for match in MATCHES]


def test_the_loop_keeps_going_while_the_publisher_is_unavailable(
    loop: OutboxRelayLoop, batches: FakeIngestionBatchQueue, publisher: FakeEventPublisher
) -> None:
    publisher.reachable = False
    loop.start()
    eventually(lambda: publisher.refused > 2, within=WITHIN, every=PAUSE)
    pending_while_unavailable = batches.pending_events()

    publisher.reachable = True

    eventually(lambda: batches.pending_events() == 0, within=WITHIN, every=PAUSE)
    assert pending_while_unavailable == len(MATCHES)
    assert published_matches(publisher) == [str(match).encode() for match in MATCHES]


def test_stopping_ends_the_relay_thread(loop: OutboxRelayLoop) -> None:
    loop.start()
    started = len(relay_threads())

    loop.stop()

    assert (started, relay_threads()) == (1, [])
