# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import os
import socket
import subprocess
import sys
from collections.abc import Iterator
from datetime import timedelta
from pathlib import Path

import httpx2
import pytest
from support.compose import compose_image
from support.ingestion_batches import COMMIT
from support.polling import eventually
from support.wiremock import Reply, WireMock
from testcontainers.community.minio import MinioContainer
from testcontainers.community.mongodb import MongoDbContainer
from testcontainers.community.postgres import PostgresContainer
from testcontainers.core.container import DockerContainer

from ingestion.config import CONFIG_FILE_VARIABLE
from ingestion.persistence.mongo_raw_record_store import MongoRawRecordStore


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

    def environment(self) -> dict[str, str]:
        config = self.minio.get_config()
        return {
            "MONGODB_URL": f"{self.mongodb.get_connection_url().rstrip('/')}/ingestion?authSource=admin",
            "MINIO_ENDPOINT": config["endpoint"],
            "MINIO_ACCESS_KEY": config["access_key"],
            "MINIO_SECRET_KEY": config["secret_key"],
        }


def free_port() -> int:
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port: int = listener.getsockname()[1]
        return port


@pytest.fixture(scope="module")
def wiremock() -> Iterator[WireMock]:
    with DockerContainer(compose_image("wiremock")).with_exposed_ports(8080) as container:
        server = WireMock(f"http://{container.get_container_host_ip()}:{container.get_exposed_port(8080)}")
        eventually(server.healthy, within=timedelta(seconds=60), every=timedelta(milliseconds=200))
        yield server


def service_environment(
    postgres: PostgresContainer, stores: Stores, port: int, management_port: int | None = None
) -> dict[str, str]:
    environment = {
        name: value for name, value in os.environ.items() if not name.startswith(("PG", "OTEL_", "MONGODB_", "MINIO_"))
    }
    return (
        environment
        | stores.environment()
        | {
            "PGHOST": postgres.get_container_host_ip(),
            "PGPORT": str(postgres.get_exposed_port(5432)),
            "PGUSER": postgres.username,
            "PGPASSWORD": postgres.password,
            "PGDATABASE": postgres.dbname,
            "PORT": str(port),
            "MANAGEMENT_PORT": str(free_port() if management_port is None else management_port),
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
        [sys.executable, "-m", "ingestion"], env=service_environment(postgres, stores, port), stdout=subprocess.PIPE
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
            [sys.executable, "-m", "ingestion"], env=service_environment(postgres, stores, port), stdout=subprocess.PIPE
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
    with subprocess.Popen([sys.executable, "-m", "ingestion"], env=environment, stdout=subprocess.PIPE) as service:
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
            stdout=subprocess.PIPE,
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
