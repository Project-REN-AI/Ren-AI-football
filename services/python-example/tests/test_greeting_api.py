# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from fastapi.testclient import TestClient


def test_returns_greeting(client: TestClient) -> None:
    response = client.get("/greetings/Scout")

    assert response.status_code == 200
    assert response.json() == {"message": "Hello, Scout!"}


def test_blank_name_is_unprocessable(client: TestClient) -> None:
    response = client.get("/greetings/%20")

    assert response.status_code == 422
