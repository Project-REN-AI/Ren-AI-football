# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
class FakeGreetingStore:
    """In-memory GreetingStore, held to the adapter by the GreetingStore contract suite."""

    def __init__(self) -> None:
        self._messages: list[str] = []

    def save(self, message: str) -> None:
        self._messages.append(message)

    def messages(self) -> list[str]:
        return list(self._messages)
