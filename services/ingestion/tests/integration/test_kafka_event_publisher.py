# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator
from datetime import timedelta
from uuid import uuid4

import pytest
from kafka_broker import kafka_broker
from support.event_publisher_contract import EventPublisherContract, PublisherUnderTest
from support.kafka_topic import read_topic

from ingestion.messaging.kafka_event_publisher import KafkaEventPublisher

READ_WITHIN = timedelta(seconds=30)


@pytest.fixture(scope="module")
def kafka() -> Iterator[str]:
    with kafka_broker() as bootstrap_servers:
        yield bootstrap_servers


class TestKafkaEventPublisher(EventPublisherContract):
    @pytest.fixture
    def publishing(self, kafka: str) -> Iterator[PublisherUnderTest]:
        topic = f"ingestion.batch.ingested.{uuid4().hex}"
        publisher = KafkaEventPublisher(kafka, topic)
        yield PublisherUnderTest(publisher, lambda count: read_topic(kafka, topic, count, READ_WITHIN))
        publisher.close()

    @pytest.fixture
    def unreachable_publisher(self) -> Iterator[KafkaEventPublisher]:
        publisher = KafkaEventPublisher("127.0.0.1:1", timeout=timedelta(seconds=1))
        yield publisher
        publisher.close()
