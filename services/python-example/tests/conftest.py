# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest
from fastapi.testclient import TestClient

from python_example.api.app import create_app


@pytest.fixture
def client() -> TestClient:
    return TestClient(create_app())
