# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import os
import random
import secrets

import pytest

SEED_VARIABLE = "REN_FOOTBALL_TEST_SEED"
MAX_SEED = 2**31 - 1


def ren_football_test_seed() -> int:
    """Return the seed of this test run, read from ``REN_FOOTBALL_TEST_SEED``.

    Without it, draw one and keep it in ``REN_FOOTBALL_TEST_SEED``, so the xdist workers started afterwards share it.
    As a plugin, it also shuffles with pytest-random-order by this seed when ``--random-order-seed`` is empty or
    left out, and prints ``REN_FOOTBALL_TEST_SEED=<seed>`` at the end of the run.
    Raise ValueError if the variable is not an integer.
    """
    value = os.environ.get(SEED_VARIABLE) or str(secrets.randbelow(MAX_SEED) + 1)
    try:
        seed = int(value)
    except ValueError:
        raise ValueError(f"{SEED_VARIABLE} must be an integer, got {value!r}") from None
    os.environ[SEED_VARIABLE] = value
    return seed


RANDOM_ORDER_SEED = "random_order_seed"
RANDOM_ORDER_DEFAULT = "default:"


@pytest.hookimpl(tryfirst=True)
def pytest_configure(config: pytest.Config) -> None:
    seed = ren_football_test_seed()
    random_order_seed = getattr(config.option, RANDOM_ORDER_SEED, None)
    if random_order_seed == "":
        setattr(config.option, RANDOM_ORDER_SEED, str(seed))
    elif random_order_seed is not None and random_order_seed.startswith(RANDOM_ORDER_DEFAULT):
        setattr(config.option, RANDOM_ORDER_SEED, f"{RANDOM_ORDER_DEFAULT}{seed}")


def pytest_terminal_summary(terminalreporter: pytest.TerminalReporter) -> None:
    terminalreporter.write_line(f"{SEED_VARIABLE}={ren_football_test_seed()}")


@pytest.fixture
def seeded_random() -> random.Random:
    """A generator seeded with the run's seed: rerunning with the printed ``REN_FOOTBALL_TEST_SEED`` repeats it."""
    return random.Random(ren_football_test_seed())
