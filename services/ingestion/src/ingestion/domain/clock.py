# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import datetime
from typing import Protocol


class Clock(Protocol):
    """The only source of the current time for the domain."""

    def now(self) -> datetime:
        """Return the current instant, timezone-aware in UTC."""
