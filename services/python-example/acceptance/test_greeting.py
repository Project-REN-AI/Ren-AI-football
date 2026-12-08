# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import httpx2
from fastapi.testclient import TestClient
from pytest_bdd import parsers, scenarios, then, when

scenarios("greeting.feature")


@when(parsers.parse('a visitor asks for a greeting for "{name}"'), target_fixture="response")
def ask_for_greeting(client: TestClient, name: str) -> httpx2.Response:
    return client.get("/greetings", params={"name": name})


@then(parsers.parse('the service answers with the greeting "{greeting}"'))
def answers_with_greeting(response: httpx2.Response, greeting: str) -> None:
    assert response.status_code == 200
    assert response.json() == {"message": greeting}
