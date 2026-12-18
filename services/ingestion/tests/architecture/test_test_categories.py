# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from pathlib import Path

import pytest

CATEGORIES_CONFTEST = Path(__file__).parents[2] / "conftest.py"
PASSING_TEST = "def test_passes() -> None:\n    pass\n"
SERVICE_TESTS = {
    "tests/test_domain.py": PASSING_TEST,
    "tests/integration/test_repository.py": PASSING_TEST,
    "tests/architecture/test_layers.py": PASSING_TEST,
    "tests/smoke/test_source.py": PASSING_TEST,
    "acceptance/test_greeting_steps.py": PASSING_TEST,
    "acceptance/integration/test_storage_steps.py": PASSING_TEST,
}


@pytest.fixture
def service(pytester: pytest.Pytester) -> pytest.Pytester:
    pytester.makeconftest(CATEGORIES_CONFTEST.read_text())
    for relative_path, source in SERVICE_TESTS.items():
        path = pytester.path / relative_path
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
    return pytester


def selected_files(service: pytest.Pytester, category: str) -> set[str]:
    result = service.runpytest("--strict-markers", "-q", "--collect-only", "-m", category)
    return {line.split("::")[0] for line in result.outlines if "::" in line}


@pytest.mark.parametrize(
    ("category", "files"),
    [
        ("unit", {"tests/test_domain.py", "acceptance/test_greeting_steps.py"}),
        ("integration", {"tests/integration/test_repository.py", "acceptance/integration/test_storage_steps.py"}),
        ("architecture", {"tests/architecture/test_layers.py"}),
        ("smoke", {"tests/smoke/test_source.py"}),
        ("acceptance", {"acceptance/test_greeting_steps.py", "acceptance/integration/test_storage_steps.py"}),
    ],
)
def test_category_comes_from_the_directory_of_the_test(
    service: pytest.Pytester, category: str, files: set[str]
) -> None:
    assert selected_files(service, category) == files


def test_every_test_has_exactly_one_resource_category(service: pytest.Pytester) -> None:
    by_category = [selected_files(service, category) for category in ("unit", "integration", "architecture", "smoke")]

    assert sorted(file for files in by_category for file in files) == sorted(SERVICE_TESTS)
