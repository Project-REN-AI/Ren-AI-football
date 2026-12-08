# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import UTC, datetime, timedelta
from zoneinfo import ZoneInfo

import pytest
from support.clock import FakeClock

START = datetime(2026, 12, 8, 12, 0, tzinfo=UTC)


def test_stands_still_until_advanced() -> None:
    clock = FakeClock(START)

    assert clock.now() == START
    assert clock.now() == START


def test_moves_forward_by_exactly_the_advance() -> None:
    clock = FakeClock(START)

    clock.advance(timedelta(minutes=90))

    assert clock.now() == datetime(2026, 12, 8, 13, 30, tzinfo=UTC)


def test_tells_the_time_in_utc_whatever_the_zone_it_starts_in() -> None:
    clock = FakeClock(datetime(2026, 3, 28, 12, 0, tzinfo=ZoneInfo("Europe/London")))

    clock.advance(timedelta(hours=24))

    assert clock.now() == datetime(2026, 3, 29, 12, 0, tzinfo=UTC)
    assert clock.now().utcoffset() == timedelta(0)


def test_refuses_a_start_without_a_time_zone() -> None:
    with pytest.raises(ValueError, match="time zone"):
        FakeClock(datetime(2026, 12, 8, 12, 0))
