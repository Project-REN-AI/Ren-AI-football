# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from fastapi.testclient import TestClient


def test_returns_greeting(client: TestClient) -> None:
    response = client.get("/greetings?name=Ren%20Football")

    assert response.status_code == 200
    assert response.json() == {"message": "Hello, Ren Football!"}
