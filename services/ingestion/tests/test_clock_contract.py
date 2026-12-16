# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable
from datetime import UTC, datetime, timedelta

import pytest
from support.clock import FakeClock

from ingestion.adapters.clock import SystemClock
from ingestion.domain.clock import Clock

START = datetime(2026, 12, 8, 12, 0, tzinfo=UTC)


@pytest.fixture(params=[lambda: FakeClock(START), SystemClock], ids=["fake", "system"])
def clock(request: pytest.FixtureRequest) -> Clock:
    make: Callable[[], Clock] = request.param
    return make()


def test_tells_the_time_in_utc(clock: Clock) -> None:
    assert clock.now().utcoffset() == timedelta(0)
