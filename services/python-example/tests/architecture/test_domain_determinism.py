# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from pathlib import Path

import pytest
from support.ruff import SERVICE_ROOT, banned_api_findings

DOMAIN = Path("src/python_example/domain")
DOMAIN_MODULE = (DOMAIN / "greeting.py").as_posix()
CLOCK = "The domain reads the time only through the Clock port"
RANDOMNESS = "The domain draws randomness only through a generator port"


@pytest.mark.parametrize(
    ("source", "finding"),
    [
        ("from datetime import datetime\n\ndatetime.now()\n", f"`datetime.datetime.now` is banned: {CLOCK}"),
        ("import datetime as dt\n\ndt.datetime.utcnow()\n", f"`datetime.datetime.utcnow` is banned: {CLOCK}"),
        ("from datetime import datetime\n\ndatetime.today()\n", f"`datetime.datetime.today` is banned: {CLOCK}"),
        ("from datetime import date\n\ndate.today()\n", f"`datetime.date.today` is banned: {CLOCK}"),
        ("import time\n\ntime.time()\n", f"`time` is banned: {CLOCK}"),
        ("from time import monotonic\n\nmonotonic()\n", f"`time` is banned: {CLOCK}"),
        ("import random\n\nrandom.random()\n", f"`random` is banned: {RANDOMNESS}"),
        ("from secrets import token_hex\n\ntoken_hex()\n", f"`secrets` is banned: {RANDOMNESS}"),
        ("import os\n\nos.urandom(8)\n", f"`os.urandom` is banned: {RANDOMNESS}"),
        ("from os import getrandom\n\ngetrandom(8)\n", f"`os.getrandom` is banned: {RANDOMNESS}"),
        ("import ssl\n\nssl.RAND_bytes(8)\n", f"`ssl.RAND_bytes` is banned: {RANDOMNESS}"),
        ("from uuid import uuid4\n\nuuid4()\n", f"`uuid.uuid4` is banned: {RANDOMNESS}"),
        ("import uuid\n\nuuid.uuid1()\n", f"`uuid.uuid1` is banned: {RANDOMNESS}"),
    ],
    ids=[
        "datetime.now",
        "datetime.utcnow through a module alias",
        "datetime.today",
        "date.today",
        "time.time",
        "time.monotonic",
        "random",
        "secrets",
        "os.urandom",
        "os.getrandom",
        "ssl.RAND_bytes",
        "uuid4",
        "uuid1",
    ],
)
def test_rejects_the_platform_clock_and_randomness_in_the_domain(source: str, finding: str) -> None:
    assert banned_api_findings(DOMAIN_MODULE, source) == [finding]


@pytest.mark.parametrize(
    ("path", "source"),
    [
        (
            DOMAIN_MODULE,
            "from datetime import UTC, datetime, timedelta\n\ndatetime(2026, 1, 1, tzinfo=UTC) + timedelta(1)\n",
        ),
        (DOMAIN_MODULE, "from uuid import UUID\n\nUUID(int=1)\n"),
        ("src/python_example/adapters/clock.py", "from datetime import datetime\n\ndatetime.now()\n"),
    ],
    ids=["datetime values", "uuid values", "the platform clock outside the domain"],
)
def test_accepts_deterministic_values_in_the_domain_and_the_platform_clock_outside_it(path: str, source: str) -> None:
    assert banned_api_findings(path, source) == []


def test_domain_reads_neither_the_platform_clock_nor_randomness() -> None:
    assert [
        finding
        for module in sorted((SERVICE_ROOT / DOMAIN).rglob("*.py"))
        for finding in banned_api_findings(module.relative_to(SERVICE_ROOT).as_posix(), module.read_text())
    ] == []
