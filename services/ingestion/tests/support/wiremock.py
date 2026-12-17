# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import base64
from dataclasses import dataclass
from datetime import timedelta

import httpx2


@dataclass(frozen=True)
class Reply:
    """One answer of a stub: ``status`` with ``body`` and ``headers``, after ``delay``."""

    status: int = 200
    body: bytes = b""
    delay: timedelta = timedelta(0)
    headers: tuple[tuple[str, str], ...] = ()


class WireMock:
    """The admin API of a WireMock server at ``base_url``."""

    def __init__(self, base_url: str) -> None:
        self.base_url = base_url

    def reset(self) -> None:
        httpx2.post(f"{self.base_url}/__admin/reset").raise_for_status()

    def answer(self, path: str, *replies: Reply) -> None:
        """Answer GET ``path`` with ``replies`` in turn, repeating the last one."""
        scenario = f"replies of {path}"
        for index, reply in enumerate(replies):
            mapping: dict[str, object] = {
                "request": {"method": "GET", "url": path},
                "response": {
                    "status": reply.status,
                    "base64Body": base64.b64encode(reply.body).decode(),
                    "fixedDelayMilliseconds": int(reply.delay.total_seconds() * 1000),
                    "headers": dict(reply.headers),
                },
            }
            if len(replies) > 1:
                mapping |= {
                    "scenarioName": scenario,
                    "requiredScenarioState": "Started" if index == 0 else f"reply {index}",
                    **({"newScenarioState": f"reply {index + 1}"} if index < len(replies) - 1 else {}),
                }
            httpx2.post(f"{self.base_url}/__admin/mappings", json=mapping).raise_for_status()

    def healthy(self) -> bool:
        try:
            return httpx2.get(f"{self.base_url}/__admin/health").status_code == 200
        except httpx2.TransportError:
            return False

    def requests_to(self, path: str) -> int:
        response = httpx2.post(f"{self.base_url}/__admin/requests/count", json={"method": "GET", "url": path})
        response.raise_for_status()
        count: int = response.json()["count"]
        return count
