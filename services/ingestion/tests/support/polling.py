# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import threading
import time
from collections.abc import Callable
from datetime import timedelta


def eventually(condition: Callable[[], bool], *, within: timedelta, every: timedelta) -> None:
    """Poll ``condition`` every ``every`` until it holds; raise AssertionError if it still fails after ``within``."""
    deadline = time.monotonic() + within.total_seconds()
    pause = threading.Event()
    while not condition():
        if time.monotonic() >= deadline:
            raise AssertionError(f"condition not met within {within}")
        pause.wait(every.total_seconds())
