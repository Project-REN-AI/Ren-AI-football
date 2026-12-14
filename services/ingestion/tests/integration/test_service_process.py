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
from support.polling import eventually
from testcontainers.community.postgres import PostgresContainer

from ingestion.config import CONFIG_FILE_VARIABLE


@pytest.fixture(scope="module")
def postgres() -> Iterator[PostgresContainer]:
    with PostgresContainer(compose_image("postgres"), driver=None) as container:
        yield container


def free_port() -> int:
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port: int = listener.getsockname()[1]
        return port


def service_environment(postgres: PostgresContainer, port: int) -> dict[str, str]:
    environment = {name: value for name, value in os.environ.items() if not name.startswith(("PG", "OTEL_"))}
    return environment | {
        "PGHOST": postgres.get_container_host_ip(),
        "PGPORT": str(postgres.get_exposed_port(5432)),
        "PGUSER": postgres.username,
        "PGPASSWORD": postgres.password,
        "PGDATABASE": postgres.dbname,
        "PORT": str(port),
    }


def status(url: str) -> int | None:
    try:
        return httpx2.get(url).status_code
    except httpx2.TransportError:
        return None


def answers(url: str) -> bool:
    return status(url) == 200


def test_starts_migrated_and_ready_with_the_default_configuration(postgres: PostgresContainer) -> None:
    port = free_port()
    with subprocess.Popen(
        [sys.executable, "-m", "ingestion"], env=service_environment(postgres, port), stdout=subprocess.PIPE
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


def test_refuses_to_start_with_an_edition_listed_twice(postgres: PostgresContainer, tmp_path: Path) -> None:
    config = tmp_path / "ingestion.toml"
    edition = "[[editions]]\ncompetition = 43\nseason = 106\n"
    config.write_text(f'open_data_commit = "{"a" * 40}"\n{edition}{edition}')
    environment = service_environment(postgres, free_port()) | {CONFIG_FILE_VARIABLE: str(config)}

    result = subprocess.run(
        [sys.executable, "-m", "ingestion"], env=environment, capture_output=True, text=True, timeout=30, check=False
    )

    assert result.returncode != 0
    assert "editions lists more than once: competition 43 season 106" in result.stderr


def test_stops_being_ready_but_stays_live_once_postgres_stops_answering() -> None:
    port = free_port()
    readyz = f"http://127.0.0.1:{port}/readyz"
    with (
        PostgresContainer(compose_image("postgres"), driver=None) as postgres,
        subprocess.Popen(
            [sys.executable, "-m", "ingestion"], env=service_environment(postgres, port), stdout=subprocess.PIPE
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
