# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator
from contextlib import contextmanager
from datetime import timedelta

from support.compose import compose_image
from support.kafka_topic import broker_answers
from support.network import free_port
from support.polling import eventually
from testcontainers.core.container import DockerContainer

KRAFT_SINGLE_NODE = {
    "KAFKA_NODE_ID": "1",
    "KAFKA_PROCESS_ROLES": "broker,controller",
    "KAFKA_LISTENERS": "PLAINTEXT://:9092,CONTROLLER://:9093",
    "KAFKA_CONTROLLER_LISTENER_NAMES": "CONTROLLER",
    "KAFKA_LISTENER_SECURITY_PROTOCOL_MAP": "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT",
    "KAFKA_CONTROLLER_QUORUM_VOTERS": "1@localhost:9093",
    "KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR": "1",
    "KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR": "1",
    "KAFKA_TRANSACTION_STATE_LOG_MIN_ISR": "1",
    "KAFKA_NUM_PARTITIONS": "3",
    "KAFKA_HEAP_OPTS": "-Xms384m -Xmx384m",
}


@contextmanager
def kafka_broker() -> Iterator[str]:
    """Run a single-node Kafka of the image in the root Compose and yield its bootstrap servers once it answers."""
    port = free_port()
    container = DockerContainer(compose_image("kafka")).with_bind_ports(9092, port)
    bootstrap_servers = f"{container.get_container_host_ip()}:{port}"
    for name, value in (KRAFT_SINGLE_NODE | {"KAFKA_ADVERTISED_LISTENERS": f"PLAINTEXT://{bootstrap_servers}"}).items():
        container.with_env(name, value)
    with container:
        eventually(lambda: broker_answers(bootstrap_servers), within=timedelta(seconds=60), every=timedelta(seconds=1))
        yield bootstrap_servers
