# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import re
from collections.abc import Callable

import pytest
from fastapi.testclient import TestClient
from support.app import ingestion_app
from support.service import ServiceUnderTest

pytest_plugins = ["pytester", "support.seed"]

UNIT = "unit"
INTEGRATION = "integration"
ARCHITECTURE = "architecture"
ACCEPTANCE = "acceptance"
SMOKE = "smoke"
CATEGORIES = {
    UNIT: "runs in process, without Docker or network (C1)",
    INTEGRATION: "needs Docker through Testcontainers; lives under an integration directory (C2)",
    ARCHITECTURE: "checks a structural rule of the code; lives under an architecture directory (C2)",
    SMOKE: "reads a real third-party service over the network; lives under a smoke directory (C4, nightly)",
    ACCEPTANCE: "Gherkin scenario under acceptance/, also unit or integration by its directory",
}
PENDING = "pending"
ISSUE = "issue"
ISSUE_TAG = re.compile(r"issue-(\d+)")
SCENARIO_TAGS = {
    PENDING: "Pending Scenario, excluded from every run until the ticket it cites lands",
    f"{ISSUE}(number)": "the ticket a Pending Scenario cites with @issue-<n>",
}


def pytest_configure(config: pytest.Config) -> None:
    for name, description in (CATEGORIES | SCENARIO_TAGS).items():
        config.addinivalue_line("markers", f"{name}: {description}")


def pytest_bdd_apply_tag(tag: str, function: Callable[..., object]) -> bool | None:
    if issue := ISSUE_TAG.fullmatch(tag):
        pytest.mark.issue(int(issue.group(1)))(function)
        return True
    return None


def pytest_collection_modifyitems(config: pytest.Config, items: list[pytest.Item]) -> None:
    for item in items:
        directories = item.path.relative_to(config.rootpath).parts[:-1]
        item.add_marker(_resource_category(directories))
        if directories[:1] == (ACCEPTANCE,):
            item.add_marker(ACCEPTANCE)
    pending = [item for item in items if item.get_closest_marker(PENDING)]
    if pending:
        config.hook.pytest_deselected(items=pending)
        items[:] = [item for item in items if not item.get_closest_marker(PENDING)]


def _resource_category(directories: tuple[str, ...]) -> str:
    if INTEGRATION in directories:
        return INTEGRATION
    if ARCHITECTURE in directories:
        return ARCHITECTURE
    if SMOKE in directories:
        return SMOKE
    return UNIT


@pytest.fixture
def client() -> TestClient:
    return TestClient(ingestion_app())


@pytest.fixture
def ingestion_service() -> ServiceUnderTest:
    return ServiceUnderTest()
