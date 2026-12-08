# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from pathlib import Path

import pytest

SERVICE_ROOT = Path(__file__).parents[2]
FEATURE = """Feature: Greeting

  Scenario: Greet a visitor
    Given a visitor

  @pending @issue-999
  Scenario: Greet a visitor in their language
    Given a visitor
"""
STEPS = """from pytest_bdd import given, scenarios

scenarios("greeting.feature")


@given("a visitor")
def visitor() -> None:
    pass
"""


@pytest.fixture
def service(pytester: pytest.Pytester) -> pytest.Pytester:
    pytester.makeconftest((SERVICE_ROOT / "conftest.py").read_text())
    acceptance = pytester.mkdir("acceptance")
    (acceptance / "conftest.py").write_text((SERVICE_ROOT / "acceptance" / "conftest.py").read_text())
    (acceptance / "greeting.feature").write_text(FEATURE)
    (acceptance / "test_pending_scenario_fixture.py").write_text(STEPS)
    return pytester


@pytest.mark.parametrize("category", ["unit", "acceptance", "unit and acceptance"])
def test_runner_excludes_pending_scenarios(service: pytest.Pytester, category: str) -> None:
    result = service.runpytest("--strict-markers", "-m", category)

    result.assert_outcomes(passed=1, deselected=1)
    assert result.ret == pytest.ExitCode.OK


def test_runner_excludes_pending_scenarios_without_a_category(service: pytest.Pytester) -> None:
    result = service.runpytest("--strict-markers", "-v")

    result.stdout.fnmatch_lines(["*test_greet_a_visitor PASSED*"])
    result.stdout.no_fnmatch_line("*in_their_language*")
    result.assert_outcomes(passed=1, deselected=1)
