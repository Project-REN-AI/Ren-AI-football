# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
class FakeGreetingStore:
    """In-memory GreetingStore keeping every saved message in save order."""

    def __init__(self) -> None:
        self._messages: list[str] = []

    def save(self, message: str) -> None:
        self._messages.append(message)

    def messages(self) -> list[str]:
        return list(self._messages)
