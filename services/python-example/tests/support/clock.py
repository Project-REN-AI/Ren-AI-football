# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import UTC, datetime, timedelta


class FakeClock:
    """Clock that stands still at ``start``, told in UTC, until the test advances it."""

    def __init__(self, start: datetime) -> None:
        if start.utcoffset() is None:
            raise ValueError(f"the clock needs a start with a time zone, got {start!r}")
        self._now = start.astimezone(UTC)

    def now(self) -> datetime:
        return self._now

    def advance(self, by: timedelta) -> None:
        self._now += by
