# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
import subprocess
import sys
from pathlib import Path

import pytest

SERVICE_ROOT = Path(__file__).parents[2]
RUFF_BANNED_API = [sys.executable, "-m", "ruff", "check", "--no-cache", "--select", "TID251", "--output-format", "json"]
MOCK = "Mocks are banned in tests: use the Fake of the port (Fake<Port>), checked by its contract suite. See ADR-0012"
SLEEP = "Sleeping is banned in tests: poll the condition with a deadline instead"
TESTCONTAINERS = "Testcontainers needs Docker: only integration tests use it, under tests/integration. See ADR-0015"
USES_TESTCONTAINERS = "from testcontainers.postgres import PostgresContainer\n\nPostgresContainer()\n"
MOCKS = "from unittest import mock\n\nmock.Mock()\n"
SLEEPS = "import time\n\ntime.sleep(1)\n"


def banned_api_findings(path: str, source: str) -> list[str]:
    result = subprocess.run(
        [*RUFF_BANNED_API, "--stdin-filename", path, "-"],
        input=source,
        cwd=SERVICE_ROOT,
        capture_output=True,
        text=True,
        check=False,
    )
    return [finding["message"] for finding in json.loads(result.stdout)]


@pytest.mark.parametrize(
    ("path", "source", "finding"),
    [
        ("tests/test_greeting.py", MOCKS, f"`unittest.mock` is banned: {MOCK}"),
        ("tests/test_greeting.py", "from unittest.mock import patch\n\npatch\n", f"`unittest.mock` is banned: {MOCK}"),
        ("tests/integration/test_store.py", "import pytest_mock\n\npytest_mock\n", f"`pytest_mock` is banned: {MOCK}"),
        ("tests/test_greeting.py", SLEEPS, f"`time.sleep` is banned: {SLEEP}"),
        ("tests/integration/test_store.py", SLEEPS, f"`time.sleep` is banned: {SLEEP}"),
        ("tests/test_greeting.py", USES_TESTCONTAINERS, f"`testcontainers` is banned: {TESTCONTAINERS}"),
        ("tests/architecture/test_layers.py", USES_TESTCONTAINERS, f"`testcontainers` is banned: {TESTCONTAINERS}"),
        ("src/python_example/api/app.py", USES_TESTCONTAINERS, f"`testcontainers` is banned: {TESTCONTAINERS}"),
        ("conftest.py", SLEEPS, f"`time.sleep` is banned: {SLEEP}"),
        ("acceptance/test_greeting_steps.py", MOCKS, f"`unittest.mock` is banned: {MOCK}"),
    ],
    ids=[
        "mock module in a unit test",
        "mock member in a unit test",
        "pytest-mock in an integration test",
        "sleep in a unit test",
        "sleep in an integration test",
        "testcontainers in a unit test",
        "testcontainers in an architecture test",
        "testcontainers in production code",
        "sleep in the root conftest",
        "mock in an acceptance step",
    ],
)
def test_rejects_a_banned_test_api_saying_what_to_use(path: str, source: str, finding: str) -> None:
    assert banned_api_findings(path, source) == [finding]


@pytest.mark.parametrize(
    ("path", "source"),
    [
        ("tests/integration/test_store.py", USES_TESTCONTAINERS),
        ("src/python_example/api/app.py", SLEEPS),
        ("tests/test_greeting.py", "from unittest import mock  # noqa: TID251 See ADR-0012\n"),
    ],
    ids=["testcontainers in an integration test", "sleep in production code", "mock suppressed under ADR-0012"],
)
def test_accepts_an_allowed_api_use(path: str, source: str) -> None:
    assert banned_api_findings(path, source) == []
