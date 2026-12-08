# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import datetime, timedelta


class FakeClock:
    """Clock that stands still at ``start`` until the test advances it."""

    def __init__(self, start: datetime) -> None:
        if start.utcoffset() != timedelta(0):
            raise ValueError(f"the clock tells the time in UTC, got {start!r}")
        self._now = start

    def now(self) -> datetime:
        return self._now

    def advance(self, by: timedelta) -> None:
        self._now += by
