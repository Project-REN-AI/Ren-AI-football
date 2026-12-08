# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import UTC, datetime, timedelta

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


def test_refuses_a_start_outside_utc() -> None:
    with pytest.raises(ValueError, match="UTC"):
        FakeClock(datetime(2026, 12, 8, 12, 0))
