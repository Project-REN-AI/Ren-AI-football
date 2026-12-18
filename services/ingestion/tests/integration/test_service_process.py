# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
import os
import subprocess
import sys
import time
from collections.abc import Iterator
from datetime import timedelta
from pathlib import Path
from uuid import uuid4

import httpx2
import psycopg
import pytest
from kafka_broker import kafka_broker
from psycopg import sql
from psycopg.conninfo import make_conninfo
from support.compose import compose_image
from support.contract import ingestion_batch_ingested_violations
from support.ingestion_batches import COMMIT, WORLD_CUP_2022
from support.kafka_topic import read_topic
from support.network import free_port
from support.open_data_samples import (
    BROKEN_EVENTS,
    BROKEN_EVENTS_ERROR,
    competitions,
    encoded,
    events,
    lineups,
    three_sixty,
)
from support.open_data_samples import matches as sample_matches
from support.polling import eventually
from support.wiremock import Reply, WireMock
from testcontainers.community.minio import MinioContainer
from testcontainers.community.mongodb import MongoDbContainer
from testcontainers.community.postgres import PostgresContainer
from testcontainers.core.container import DockerContainer

from ingestion.config import CONFIG_FILE_VARIABLE
from ingestion.messaging.ingestion_batch_ingested_message import INGESTION_BATCH_INGESTED_TOPIC
from ingestion.persistence.mongo_raw_record_store import MongoRawRecordStore

WITHIN = timedelta(seconds=60)
EVERY = timedelta(milliseconds=200)
WORLD_CUP_MATCHES = [{"match_id": 3857256}, {"match_id": 3869685}]
UNREACHABLE_KAFKA = "127.0.0.1:1"
RELAY_ATTEMPT = timedelta(seconds=12)


@pytest.fixture(scope="module")
def kafka() -> Iterator[str]:
    with kafka_broker() as bootstrap_servers:
        yield bootstrap_servers


@pytest.fixture(scope="module")
def postgres() -> Iterator[PostgresContainer]:
    with PostgresContainer(compose_image("postgres"), driver=None) as container:
        yield container


@pytest.fixture(scope="module")
def mongodb() -> Iterator[MongoDbContainer]:
    with MongoDbContainer(compose_image("mongodb")) as container:
        wait_until_answering(container)
        yield container


def wait_until_answering(mongodb: MongoDbContainer) -> None:
    store = MongoRawRecordStore(f"{mongodb.get_connection_url().rstrip('/')}/ingestion?authSource=admin")
    eventually(store.ready, within=timedelta(seconds=60), every=timedelta(milliseconds=200))


@pytest.fixture(scope="module")
def minio() -> Iterator[MinioContainer]:
    with MinioContainer(compose_image("minio")) as container:
        yield container


@pytest.fixture(scope="module")
def stores(mongodb: MongoDbContainer, minio: MinioContainer) -> "Stores":
    return Stores(mongodb, minio)


class Stores:
    """The MongoDB and the MinIO the service keeps its Raw Records in."""

    def __init__(self, mongodb: MongoDbContainer, minio: MinioContainer) -> None:
        self.mongodb = mongodb
        self.minio = minio

    def environment(self, name: str = "ingestion") -> dict[str, str]:
        """The variables that point the service at the MongoDB database and the MinIO bucket both named ``name``."""
        config = self.minio.get_config()
        return {
            "MONGODB_URL": f"{self.mongodb.get_connection_url().rstrip('/')}/{name}?authSource=admin",
            "MINIO_ENDPOINT": config["endpoint"],
            "MINIO_ACCESS_KEY": config["access_key"],
            "MINIO_SECRET_KEY": config["secret_key"],
            "MINIO_BUCKET": name.replace("_", "-"),
        }


@pytest.fixture(scope="module")
def wiremock() -> Iterator[WireMock]:
    with DockerContainer(compose_image("wiremock")).with_exposed_ports(8080) as container:
        server = WireMock(f"http://{container.get_container_host_ip()}:{container.get_exposed_port(8080)}")
        eventually(server.healthy, within=timedelta(seconds=60), every=timedelta(milliseconds=200))
        yield server


def service_environment(
    postgres: PostgresContainer,
    stores: Stores,
    port: int,
    management_port: int | None = None,
    kafka: str = UNREACHABLE_KAFKA,
) -> dict[str, str]:
    """The environment of a service with a Postgres database, a MongoDB database and a MinIO bucket of its own,
    publishing to the Kafka at ``kafka``, one that does not answer unless given."""
    environment = {
        name: value
        for name, value in os.environ.items()
        if not name.startswith(("PG", "OTEL_", "MONGODB_", "MINIO_", "KAFKA_"))
    }
    database = f"ingestion_{uuid4().hex}"
    with psycopg.connect(postgres.get_connection_url(), autocommit=True) as connection:
        connection.execute(sql.SQL("CREATE DATABASE {}").format(sql.Identifier(database)))
    return (
        environment
        | stores.environment(database)
        | {
            "PGHOST": postgres.get_container_host_ip(),
            "PGPORT": str(postgres.get_exposed_port(5432)),
            "PGUSER": postgres.username,
            "PGPASSWORD": postgres.password,
            "PGDATABASE": database,
            "PORT": str(port),
            "MANAGEMENT_PORT": str(free_port() if management_port is None else management_port),
            "KAFKA_BOOTSTRAP_SERVERS": kafka,
        }
    )


def status(url: str) -> int | None:
    try:
        return httpx2.get(url).status_code
    except httpx2.TransportError:
        return None


def answers(url: str) -> bool:
    return status(url) == 200


def test_starts_migrated_and_ready_with_the_default_configuration(postgres: PostgresContainer, stores: Stores) -> None:
    port = free_port()
    with subprocess.Popen(
        [sys.executable, "-m", "ingestion"], env=service_environment(postgres, stores, port), stdout=subprocess.DEVNULL
    ) as service:
        try:
            eventually(
                lambda: answers(f"http://127.0.0.1:{port}/readyz"),
                within=timedelta(seconds=30),
                every=timedelta(milliseconds=100),
            )
            page = httpx2.get(f"http://127.0.0.1:{port}/batches").json()
        finally:
            service.terminate()

    assert page == {"items": [], "offset": 0, "limit": 50, "total": 0}


def test_is_ready_while_kafka_does_not_answer(postgres: PostgresContainer, stores: Stores) -> None:
    port = free_port()
    environment = service_environment(postgres, stores, port, kafka=UNREACHABLE_KAFKA)
    with subprocess.Popen([sys.executable, "-m", "ingestion"], env=environment, stdout=subprocess.DEVNULL) as service:
        try:
            eventually(lambda: status(f"http://127.0.0.1:{port}/livez") == 200, within=WITHIN, every=EVERY)
            ready = status(f"http://127.0.0.1:{port}/readyz")
        finally:
            service.terminate()

    assert ready == 200


def test_refuses_to_start_with_an_edition_listed_twice(
    postgres: PostgresContainer, stores: Stores, tmp_path: Path
) -> None:
    config = tmp_path / "ingestion.toml"
    edition = "[[editions]]\ncompetition = 43\nseason = 106\n"
    config.write_text(f'open_data_commit = "{"a" * 40}"\n{edition}{edition}')
    environment = service_environment(postgres, stores, free_port()) | {CONFIG_FILE_VARIABLE: str(config)}

    result = subprocess.run(
        [sys.executable, "-m", "ingestion"], env=environment, capture_output=True, text=True, timeout=30, check=False
    )

    assert result.returncode != 0
    assert "editions lists more than once: competition 43 season 106" in result.stderr


def test_stops_being_ready_but_stays_live_once_postgres_stops_answering(stores: Stores) -> None:
    port = free_port()
    readyz = f"http://127.0.0.1:{port}/readyz"
    with (
        PostgresContainer(compose_image("postgres"), driver=None) as postgres,
        subprocess.Popen(
            [sys.executable, "-m", "ingestion"],
            env=service_environment(postgres, stores, port),
            stdout=subprocess.DEVNULL,
        ) as service,
    ):
        try:
            eventually(lambda: answers(readyz), within=timedelta(seconds=30), every=timedelta(milliseconds=100))
            postgres.get_wrapped_container().pause()
            eventually(lambda: status(readyz) == 503, within=timedelta(seconds=30), every=timedelta(milliseconds=200))
            live = status(f"http://127.0.0.1:{port}/livez")
            postgres.get_wrapped_container().unpause()
        finally:
            service.terminate()

    assert live == 200


def test_plans_an_edition_on_the_management_port_from_the_open_data_url(
    postgres: PostgresContainer, stores: Stores, wiremock: WireMock, tmp_path: Path
) -> None:
    wiremock.reset()
    matches = b'[{"match_id": 3869685}, {"match_id": 3857256}]'
    competitions = b'[{"competition_id": 43, "season_id": 106}]'
    wiremock.answer(f"/{COMMIT}/data/matches/43/106.json", Reply(body=matches))
    wiremock.answer(f"/{COMMIT}/data/competitions.json", Reply(body=competitions))
    config = tmp_path / "ingestion.toml"
    config.write_text(f'open_data_commit = "{COMMIT}"\n[[editions]]\ncompetition = 43\nseason = 106\n')
    port, management_port = free_port(), free_port()
    environment = service_environment(postgres, stores, port, management_port) | {
        CONFIG_FILE_VARIABLE: str(config),
        "OPEN_DATA_URL": wiremock.base_url,
    }
    with subprocess.Popen([sys.executable, "-m", "ingestion"], env=environment, stdout=subprocess.DEVNULL) as service:
        try:
            eventually(
                lambda: answers(f"http://127.0.0.1:{port}/readyz"),
                within=timedelta(seconds=30),
                every=timedelta(milliseconds=100),
            )
            on_public_port = httpx2.post(f"http://127.0.0.1:{port}/plans").status_code
            planning = httpx2.post(
                f"http://127.0.0.1:{management_port}/plans", params={"competition": 43, "season": 106}
            )
            page = httpx2.get(f"http://127.0.0.1:{port}/batches", params={"competition": 43}).json()
            raw_records = httpx2.get(f"http://127.0.0.1:{port}/raw-records").json()["items"]
            contents = [
                httpx2.get(f"http://127.0.0.1:{port}/raw-records/{item['id']}/versions/1/content").content
                for item in raw_records
            ]
        finally:
            service.terminate()

    assert [(item["kind"], item["latest"]["version"]) for item in raw_records] == [
        ("competitions", 1),
        ("matches", 1),
    ]
    assert contents == [competitions, matches]
    assert on_public_port == 404
    assert (planning.status_code, planning.json()["created"]) == (202, 2)
    assert [(item["match"], item["state"], item["commit"]) for item in page["items"]] == [
        (3857256, "PENDING", COMMIT),
        (3869685, "PENDING", COMMIT),
    ]


def test_stops_being_ready_once_mongodb_stops_answering_but_not_once_minio_does(postgres: PostgresContainer) -> None:
    port = free_port()
    readyz = f"http://127.0.0.1:{port}/readyz"
    with MongoDbContainer(compose_image("mongodb")) as mongodb, MinioContainer(compose_image("minio")) as minio:
        wait_until_answering(mongodb)
        service = subprocess.Popen(
            [sys.executable, "-m", "ingestion"],
            env=service_environment(postgres, Stores(mongodb, minio), port),
            stdout=subprocess.DEVNULL,
        )
        try:
            eventually(lambda: answers(readyz), within=timedelta(seconds=30), every=timedelta(milliseconds=100))
            minio.get_wrapped_container().pause()
            ready_without_minio = status(readyz)
            minio.get_wrapped_container().unpause()
            mongodb.get_wrapped_container().pause()
            eventually(lambda: status(readyz) == 503, within=timedelta(seconds=30), every=timedelta(milliseconds=200))
            live = status(f"http://127.0.0.1:{port}/livez")
            mongodb.get_wrapped_container().unpause()
        finally:
            service.terminate()
            service.wait()

    assert (ready_without_minio, live) == (200, 200)


def serve_world_cup_matches(
    wiremock: WireMock, *, events_delay: timedelta = timedelta(0), broken_events_of: int | None = None
) -> None:
    """Serve the World Cup 2022 with two Matches at ``COMMIT``, each file in the shape of its schema: the events and
    the lineups of both, the events after ``events_delay``, and the 360 of the first only; the events of
    ``broken_events_of`` break their schema."""
    wiremock.reset()
    matches = [match["match_id"] for match in WORLD_CUP_MATCHES]
    wiremock.answer(f"/{COMMIT}/data/competitions.json", Reply(body=encoded(competitions([WORLD_CUP_2022]))))
    wiremock.answer(f"/{COMMIT}/data/matches/43/106.json", Reply(body=encoded(sample_matches(WORLD_CUP_2022, matches))))
    for match in matches:
        match_events = BROKEN_EVENTS if match == broken_events_of else encoded(events(match))
        wiremock.answer(f"/{COMMIT}/data/events/{match}.json", Reply(body=match_events, delay=events_delay))
        wiremock.answer(f"/{COMMIT}/data/lineups/{match}.json", Reply(body=encoded(lineups(match))))
    wiremock.answer(f"/{COMMIT}/data/three-sixty/3857256.json", Reply(body=encoded(three_sixty(3857256))))


def worker_config(tmp_path: Path, workers: int) -> Path:
    config = tmp_path / "ingestion.toml"
    config.write_text(
        f'open_data_commit = "{COMMIT}"\nworkers = {workers}\n[[editions]]\ncompetition = 43\nseason = 106\n'
    )
    return config


def batch_states(port: int) -> list[tuple[int, str]]:
    page = httpx2.get(f"http://127.0.0.1:{port}/batches").json()
    return [(item["match"], item["state"]) for item in page["items"]]


def transactions_idle_in(postgres: PostgresContainer, database: str) -> int:
    with psycopg.connect(postgres.get_connection_url()) as connection:
        [(idle,)] = connection.execute(
            "SELECT count(*) FROM pg_stat_activity WHERE datname = %s AND state = 'idle in transaction'", (database,)
        ).fetchall()
    return int(idle)


def test_the_workers_ingest_the_planned_batches_into_raw_records_and_publish_each_to_kafka(
    postgres: PostgresContainer, stores: Stores, wiremock: WireMock, kafka: str, tmp_path: Path
) -> None:
    serve_world_cup_matches(wiremock)
    port, management_port = free_port(), free_port()
    environment = service_environment(postgres, stores, port, management_port, kafka) | {
        CONFIG_FILE_VARIABLE: str(worker_config(tmp_path, 2)),
        "OPEN_DATA_URL": wiremock.base_url,
    }
    with subprocess.Popen([sys.executable, "-m", "ingestion"], env=environment, stdout=subprocess.DEVNULL) as service:
        try:
            eventually(lambda: answers(f"http://127.0.0.1:{port}/readyz"), within=WITHIN, every=EVERY)
            httpx2.post(f"http://127.0.0.1:{management_port}/plans").raise_for_status()
            eventually(
                lambda: batch_states(port) == [(3857256, "INGESTED"), (3869685, "INGESTED")], within=WITHIN, every=EVERY
            )
            raw_records = httpx2.get(f"http://127.0.0.1:{port}/raw-records").json()["items"]
            batches = httpx2.get(f"http://127.0.0.1:{port}/batches").json()["items"]
            messages = read_topic(kafka, INGESTION_BATCH_INGESTED_TOPIC, 2, WITHIN)
        finally:
            service.terminate()

    values = [json.loads(message.value) for message in messages]
    assert sorted((message.key, value["batch"]) for message, value in zip(messages, values, strict=True)) == [
        (str(batch["match"]).encode(), batch["id"]) for batch in batches
    ]
    assert [ingestion_batch_ingested_violations(value) for value in values] == [[], []]
    assert sorted(value["rawRecords"].keys() for value in values) == [
        {"events", "lineups"},
        {"events", "lineups", "three-sixty"},
    ]
    assert [[name for name, _ in message.headers] for message in messages] == [["traceparent"], ["traceparent"]]
    assert sorted((item["kind"], item.get("match"), item["latest"]["version"]) for item in raw_records) == [
        ("competitions", None, 1),
        ("events", 3857256, 1),
        ("events", 3869685, 1),
        ("lineups", 3857256, 1),
        ("lineups", 3869685, 1),
        ("matches", None, 1),
        ("three-sixty", 3857256, 1),
    ]


def test_the_api_keeps_answering_at_once_while_the_relay_cannot_reach_kafka_and_every_worker_holds_a_batch(
    postgres: PostgresContainer, stores: Stores, wiremock: WireMock, tmp_path: Path
) -> None:
    serve_world_cup_matches(wiremock)
    wiremock.answer(f"/{COMMIT}/data/events/3869685.json", Reply(body=b"[]", delay=timedelta(seconds=60)))
    config = tmp_path / "ingestion.toml"
    config.write_text(
        f'open_data_commit = "{COMMIT}"\nworkers = 1\ndatabase_pool_size = 2\n'
        "[[editions]]\ncompetition = 43\nseason = 106\n"
    )
    port, management_port = free_port(), free_port()
    environment = service_environment(postgres, stores, port, management_port) | {
        CONFIG_FILE_VARIABLE: str(config),
        "OPEN_DATA_URL": wiremock.base_url,
    }
    latencies: list[float] = []
    with subprocess.Popen([sys.executable, "-m", "ingestion"], env=environment, stdout=subprocess.DEVNULL) as service:
        try:
            eventually(lambda: answers(f"http://127.0.0.1:{port}/readyz"), within=WITHIN, every=EVERY)
            httpx2.post(f"http://127.0.0.1:{management_port}/plans").raise_for_status()
            eventually(
                lambda: (
                    batch_states(port) == [(3857256, "INGESTED"), (3869685, "PENDING")]
                    and transactions_idle_in(postgres, environment["PGDATABASE"]) == 2
                ),
                within=WITHIN,
                every=EVERY,
            )
            sampling_ends = time.monotonic() + RELAY_ATTEMPT.total_seconds()
            while time.monotonic() < sampling_ends:
                started = time.monotonic()
                httpx2.get(f"http://127.0.0.1:{port}/batches", timeout=30).raise_for_status()
                latencies.append(time.monotonic() - started)
        finally:
            service.kill()
            service.wait()

    assert max(latencies) < 2


def test_a_file_outside_its_schema_is_kept_and_rejects_the_batch_of_its_match(
    postgres: PostgresContainer, stores: Stores, wiremock: WireMock, tmp_path: Path
) -> None:
    serve_world_cup_matches(wiremock, broken_events_of=3869685)
    port, management_port = free_port(), free_port()
    environment = service_environment(postgres, stores, port, management_port) | {
        CONFIG_FILE_VARIABLE: str(worker_config(tmp_path, 2)),
        "OPEN_DATA_URL": wiremock.base_url,
    }
    with subprocess.Popen([sys.executable, "-m", "ingestion"], env=environment, stdout=subprocess.DEVNULL) as service:
        try:
            eventually(lambda: answers(f"http://127.0.0.1:{port}/readyz"), within=WITHIN, every=EVERY)
            httpx2.post(f"http://127.0.0.1:{management_port}/plans").raise_for_status()
            eventually(
                lambda: batch_states(port) == [(3857256, "INGESTED"), (3869685, "REJECTED")], within=WITHIN, every=EVERY
            )
            batches = httpx2.get(f"http://127.0.0.1:{port}/batches").json()["items"]
            [broken] = httpx2.get(
                f"http://127.0.0.1:{port}/raw-records", params={"match": 3869685, "kind": "events"}
            ).json()["items"]
            content = httpx2.get(f"http://127.0.0.1:{port}/raw-records/{broken['id']}/versions/1/content").content
        finally:
            service.terminate()

    assert [batch.get("reason") for batch in batches] == [
        None,
        f"The events file of the Match 3869685 breaks its schema at {BROKEN_EVENTS_ERROR}",
    ]
    assert broken["latest"]["validation"] == {"passed": False, "error": BROKEN_EVENTS_ERROR}
    assert content == BROKEN_EVENTS


def test_a_batch_held_by_a_killed_service_is_ingested_once_by_the_next(
    postgres: PostgresContainer, stores: Stores, wiremock: WireMock, tmp_path: Path
) -> None:
    serve_world_cup_matches(wiremock, events_delay=timedelta(seconds=3))
    port, management_port = free_port(), free_port()
    environment = service_environment(postgres, stores, port, management_port) | {
        CONFIG_FILE_VARIABLE: str(worker_config(tmp_path, 1)),
        "OPEN_DATA_URL": wiremock.base_url,
    }
    killed = subprocess.Popen([sys.executable, "-m", "ingestion"], env=environment, stdout=subprocess.DEVNULL)
    try:
        eventually(lambda: answers(f"http://127.0.0.1:{port}/readyz"), within=WITHIN, every=EVERY)
        httpx2.post(f"http://127.0.0.1:{management_port}/plans").raise_for_status()
        eventually(lambda: transactions_idle_in(postgres, environment["PGDATABASE"]) == 1, within=WITHIN, every=EVERY)
    finally:
        killed.kill()
        killed.wait()
    with subprocess.Popen([sys.executable, "-m", "ingestion"], env=environment, stdout=subprocess.DEVNULL) as service:
        try:
            eventually(
                lambda: (
                    answers(f"http://127.0.0.1:{port}/readyz")
                    and batch_states(port) == [(3857256, "INGESTED"), (3869685, "INGESTED")]
                ),
                within=WITHIN,
                every=EVERY,
            )
            raw_records = httpx2.get(f"http://127.0.0.1:{port}/raw-records", params={"match": 3857256}).json()["items"]
            versions = [
                httpx2.get(f"http://127.0.0.1:{port}/raw-records/{item['id']}/versions").json()["total"]
                for item in raw_records
            ]
        finally:
            service.terminate()

    assert sorted(item["kind"] for item in raw_records) == ["events", "lineups", "three-sixty"]
    assert versions == [1, 1, 1]


def test_a_terminated_service_finishes_the_batch_it_holds_and_exits_cleanly_even_if_terminated_again(
    postgres: PostgresContainer, stores: Stores, wiremock: WireMock, tmp_path: Path
) -> None:
    serve_world_cup_matches(wiremock, events_delay=timedelta(seconds=3))
    port, management_port = free_port(), free_port()
    environment = service_environment(postgres, stores, port, management_port) | {
        CONFIG_FILE_VARIABLE: str(worker_config(tmp_path, 1)),
        "OPEN_DATA_URL": wiremock.base_url,
    }
    with subprocess.Popen([sys.executable, "-m", "ingestion"], env=environment, stdout=subprocess.DEVNULL) as service:
        try:
            eventually(lambda: answers(f"http://127.0.0.1:{port}/readyz"), within=WITHIN, every=EVERY)
            httpx2.post(f"http://127.0.0.1:{management_port}/plans").raise_for_status()
            eventually(
                lambda: transactions_idle_in(postgres, environment["PGDATABASE"]) == 1, within=WITHIN, every=EVERY
            )
            service.terminate()
            eventually(lambda: status(f"http://127.0.0.1:{port}/livez") is None, within=WITHIN, every=EVERY)
            service.terminate()
            exit_code = service.wait(timeout=WITHIN.total_seconds())
        finally:
            service.kill()

    with psycopg.connect(make_conninfo(postgres.get_connection_url(), dbname=environment["PGDATABASE"])) as connection:
        states = connection.execute("SELECT match, state FROM ingestion_batches ORDER BY match").fetchall()
    assert exit_code == 0
    assert states == [(3857256, "INGESTED"), (3869685, "PENDING")]
