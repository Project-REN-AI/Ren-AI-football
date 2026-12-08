# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import UTC, datetime


class SystemClock:
    """Clock that reads the platform wall clock."""

    def now(self) -> datetime:
        return datetime.now(UTC)
