# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import os
import re
from pathlib import Path

import pytest

SEED_VARIABLE = "REN_FOOTBALL_TEST_SEED"
TESTS_ROOT = Path(__file__).parent
DRAWS = """
import random
from pathlib import Path

import pytest


@pytest.mark.parametrize("run", range(4))
def test_draws(seeded_random: random.Random, run: int) -> None:
    Path(f"draw-{run}.txt").write_text(str(seeded_random.random()))
"""


def run_suite(pytester: pytest.Pytester, *arguments: str) -> tuple[str, list[str]]:
    pytester.makepyfile(test_draws=DRAWS)
    result = pytester.runpytest_subprocess("-p", "support.seed", "-p", "no:cacheprovider", *arguments)
    result.assert_outcomes(passed=4)
    header = re.search(rf"^{SEED_VARIABLE}=(.*)$", result.stdout.str(), re.MULTILINE)
    assert header is not None
    return header.group(1), [(pytester.path / f"draw-{run}.txt").read_text() for run in range(4)]


@pytest.fixture
def pytester_with_support(pytester: pytest.Pytester, monkeypatch: pytest.MonkeyPatch) -> pytest.Pytester:
    monkeypatch.setenv("PYTHONPATH", str(TESTS_ROOT))
    return pytester


def test_prints_the_seed_read_from_the_environment(
    pytester_with_support: pytest.Pytester, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv(SEED_VARIABLE, "20261208")

    seed, _ = run_suite(pytester_with_support)

    assert seed == "20261208"


def test_same_seed_draws_the_same_values(
    pytester_with_support: pytest.Pytester, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv(SEED_VARIABLE, "7")
    _, first = run_suite(pytester_with_support)
    monkeypatch.setenv(SEED_VARIABLE, "8")
    _, other = run_suite(pytester_with_support)
    monkeypatch.setenv(SEED_VARIABLE, "7")
    _, again = run_suite(pytester_with_support)

    assert again == first
    assert other != first


def test_without_a_seed_draws_one_prints_it_and_that_seed_reproduces_the_run(
    pytester_with_support: pytest.Pytester, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.delenv(SEED_VARIABLE, raising=False)
    drawn, first = run_suite(pytester_with_support)
    monkeypatch.setenv(SEED_VARIABLE, drawn)
    _, reproduced = run_suite(pytester_with_support)

    assert drawn.isdigit()
    assert reproduced == first


def test_every_xdist_worker_uses_the_seed_drawn_for_the_run(
    pytester_with_support: pytest.Pytester, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.delenv(SEED_VARIABLE, raising=False)

    _, draws = run_suite(pytester_with_support, "-n", "2")

    assert len(set(draws)) == 1


def test_rejects_a_seed_that_is_not_an_integer(
    pytester_with_support: pytest.Pytester, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv(SEED_VARIABLE, "abc")
    pytester_with_support.makepyfile(test_draws=DRAWS)

    result = pytester_with_support.runpytest_subprocess("-p", "support.seed")

    assert result.ret != 0
    assert f"{SEED_VARIABLE} must be an integer, got 'abc'" in result.stderr.str()


def test_the_printed_seed_reproduces_the_shuffled_order_of_the_c3_command(
    pytester_with_support: pytest.Pytester, monkeypatch: pytest.MonkeyPatch
) -> None:
    pytester_with_support.makepyfile(
        test_order="""
import pytest
from pathlib import Path


@pytest.mark.parametrize("name", "abcdefghij")
def test_records_its_place(name: str) -> None:
    with Path("order.txt").open("a") as order:
        order.write(name)
"""
    )
    order = pytester_with_support.path / "order.txt"

    def run_c3_command() -> tuple[str, str]:
        seed_from_shell = os.environ.get(SEED_VARIABLE, "")
        result = pytester_with_support.runpytest_subprocess(
            "-q", "-p", "support.seed", "--random-order-bucket=global", f"--random-order-seed={seed_from_shell}"
        )
        result.assert_outcomes(passed=10)
        printed = re.search(rf"^{SEED_VARIABLE}=(.*)$", result.stdout.str(), re.MULTILINE)
        assert printed is not None
        recorded = order.read_text()
        order.unlink()
        return printed.group(1), recorded

    monkeypatch.delenv(SEED_VARIABLE, raising=False)
    drawn, first = run_c3_command()
    monkeypatch.setenv(SEED_VARIABLE, drawn)
    _, reproduced = run_c3_command()

    assert reproduced == first
