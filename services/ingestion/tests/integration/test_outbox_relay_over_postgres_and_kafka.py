# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
from collections.abc import Iterator, Sequence
from datetime import UTC, datetime, timedelta
from uuid import uuid4

import psycopg
import pytest
from kafka_broker import kafka_broker
from opentelemetry.sdk.trace import TracerProvider
from psycopg import sql
from psycopg.conninfo import make_conninfo
from support.compose import compose_image
from support.contract import ingestion_batch_ingested_violations
from support.ingestion_batches import COMMIT, RAW_RECORDS, WORLD_CUP_2022
from support.kafka_topic import read_topic
from testcontainers.community.postgres import PostgresContainer

from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchIngested
from ingestion.domain.ingestion_batch_queue import OutboxEvent
from ingestion.domain.outbox_relay import OutboxRelay
from ingestion.messaging.kafka_event_publisher import KafkaEventPublisher
from ingestion.persistence.migrations import migrate
from ingestion.persistence.postgres_ingestion_batch_queue import PostgresIngestionBatchQueue

MATCH = 3857256
NOW = datetime(2026, 12, 14, 18, 0, tzinfo=UTC)
READ_WITHIN = timedelta(seconds=30)


@pytest.fixture(scope="module")
def kafka() -> Iterator[str]:
    with kafka_broker() as bootstrap_servers:
        yield bootstrap_servers


@pytest.fixture(scope="module")
def postgres() -> Iterator[PostgresContainer]:
    with PostgresContainer(compose_image("postgres"), driver=None) as container:
        yield container


@pytest.fixture
def database(postgres: PostgresContainer) -> str:
    name = f"ingestion_{uuid4().hex}"
    with psycopg.connect(postgres.get_connection_url(), autocommit=True) as connection:
        connection.execute(sql.SQL("CREATE DATABASE {}").format(sql.Identifier(name)))
    conninfo = make_conninfo(postgres.get_connection_url(), dbname=name)
    migrate(conninfo)
    return conninfo


class RelayDiedError(Exception):
    """The relay died after the broker acknowledged the events and before they were marked published."""


class DyingPublisher:
    """EventPublisher that publishes through ``publisher`` and then dies, as a relay killed before marking would."""

    def __init__(self, publisher: KafkaEventPublisher) -> None:
        self._publisher = publisher

    def publish(self, events: Sequence[OutboxEvent]) -> None:
        self._publisher.publish(events)
        raise RelayDiedError(str(len(events)))


def ingest(batch: IngestionBatch) -> IngestionBatchIngested:
    return batch.ingest(RAW_RECORDS)


def test_a_relay_restarted_between_publishing_and_marking_publishes_the_event_again(database: str, kafka: str) -> None:
    topic = f"ingestion.batch.ingested.{uuid4().hex}"
    batches = PostgresIngestionBatchQueue(database)
    batches.plan(WORLD_CUP_2022, COMMIT, [MATCH])
    with TracerProvider().get_tracer("test").start_as_current_span("work"):
        batches.work_next(NOW, ingest)
    dying = KafkaEventPublisher(kafka, topic)
    try:
        with pytest.raises(RelayDiedError):
            OutboxRelay(batches, DyingPublisher(dying)).relay_next()
        pending_after_death = batches.pending_events()
    finally:
        dying.close()
        batches.close()

    restarted_batches, restarted = PostgresIngestionBatchQueue(database), KafkaEventPublisher(kafka, topic)
    try:
        relayed = OutboxRelay(restarted_batches, restarted).relay_next()
        pending_after_restart = restarted_batches.pending_events()
    finally:
        restarted.close()
        restarted_batches.close()

    messages = read_topic(kafka, topic, 2, READ_WITHIN)
    assert (pending_after_death, relayed, pending_after_restart) == (1, 1, 0)
    assert len(messages) == 2
    for message in messages:
        value = json.loads(message.value)
        assert (message.key, value["match"], ingestion_batch_ingested_violations(value)) == (b"3857256", MATCH, [])
        assert [name for name, _ in message.headers] == ["traceparent"]
