# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest
from fastapi.testclient import TestClient

from python_example.api.app import create_app

pytest_plugins = ["pytester", "support.seed"]

UNIT = "unit"
INTEGRATION = "integration"
ARCHITECTURE = "architecture"
ACCEPTANCE = "acceptance"
CATEGORIES = {
    UNIT: "runs in process, without Docker or network (C1)",
    INTEGRATION: "needs Docker through Testcontainers; lives under an integration directory (C2)",
    ARCHITECTURE: "checks a structural rule of the code; lives under an architecture directory (C2)",
    ACCEPTANCE: "Gherkin scenario under acceptance/, also unit or integration by its directory",
}


def pytest_configure(config: pytest.Config) -> None:
    for name, description in CATEGORIES.items():
        config.addinivalue_line("markers", f"{name}: {description}")


def pytest_collection_modifyitems(config: pytest.Config, items: list[pytest.Item]) -> None:
    for item in items:
        directories = item.path.relative_to(config.rootpath).parts[:-1]
        item.add_marker(_resource_category(directories))
        if directories[:1] == (ACCEPTANCE,):
            item.add_marker(ACCEPTANCE)


def _resource_category(directories: tuple[str, ...]) -> str:
    if INTEGRATION in directories:
        return INTEGRATION
    if ARCHITECTURE in directories:
        return ARCHITECTURE
    return UNIT


@pytest.fixture
def client() -> TestClient:
    return TestClient(create_app())
