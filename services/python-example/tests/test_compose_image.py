# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import re
from pathlib import Path

import pytest
from support.compose import compose_image

COMPOSE = """\
services:
  postgres:
    image: postgres:18-alpine@sha256:0000000000000000000000000000000000000000000000000000000000000000
    profiles: [examples]
  python-example:
    build:
      context: .
  placeholder:
"""


@pytest.fixture
def compose_file(tmp_path: Path) -> Path:
    path = tmp_path / "compose.yaml"
    path.write_text(COMPOSE)
    return path


def test_returns_the_image_of_the_named_service(compose_file: Path) -> None:
    assert compose_image("postgres", compose_file) == (
        "postgres:18-alpine@sha256:0000000000000000000000000000000000000000000000000000000000000000"
    )


@pytest.mark.parametrize(
    "service",
    ["redis", "python-example", "placeholder"],
    ids=["unknown service", "service built locally", "service declared empty"],
)
def test_rejects_a_service_without_an_image(compose_file: Path, service: str) -> None:
    with pytest.raises(LookupError, match=re.escape(f"service {service} has no image in {compose_file}")):
        compose_image(service, compose_file)


def test_reads_the_root_compose_file_by_default() -> None:
    assert "@sha256:" in compose_image("postgres")
