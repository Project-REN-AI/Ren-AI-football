# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import timedelta

import pytest
from support.polling import eventually


def test_returns_once_the_condition_holds() -> None:
    answers = iter([False, False, True])

    eventually(lambda: next(answers), within=timedelta(seconds=5), every=timedelta(milliseconds=1))

    assert next(answers, "exhausted") == "exhausted"


def test_fails_saying_what_did_not_happen_once_the_deadline_passes() -> None:
    with pytest.raises(AssertionError, match=r"condition not met within 0:00:00\.050000"):
        eventually(lambda: False, within=timedelta(milliseconds=50), every=timedelta(milliseconds=5))
