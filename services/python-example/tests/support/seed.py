# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import os
import random
import secrets

import pytest

SEED_VARIABLE = "SCOUT_TEST_SEED"
MAX_SEED = 2**31 - 1


def scout_test_seed() -> int:
    """Return the seed of this test run, read from ``SCOUT_TEST_SEED``.

    Without it, draw one and keep it in ``SCOUT_TEST_SEED``, so the xdist workers started afterwards share it.
    Raise ValueError if the variable is not an integer.
    """
    value = os.environ.get(SEED_VARIABLE) or str(secrets.randbelow(MAX_SEED) + 1)
    try:
        seed = int(value)
    except ValueError:
        raise ValueError(f"{SEED_VARIABLE} must be an integer, got {value!r}") from None
    os.environ[SEED_VARIABLE] = value
    return seed


def pytest_configure() -> None:
    scout_test_seed()


def pytest_report_header() -> str:
    return f"{SEED_VARIABLE}={scout_test_seed()}"


@pytest.fixture
def seeded_random() -> random.Random:
    """A generator seeded with the run's seed: rerunning with the printed ``SCOUT_TEST_SEED`` draws the same values."""
    return random.Random(scout_test_seed())
