# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from typing import Protocol


class GreetingStore(Protocol):
    """Port that keeps greeting messages, every one of them, in the order they were saved."""

    def save(self, message: str) -> None: ...

    def messages(self) -> list[str]: ...
