# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import re
from collections.abc import Callable

import pytest

PENDING = "pending"
ISSUE = "issue"
ISSUE_TAG = re.compile(r"issue-(\d+)")


def pytest_configure(config: pytest.Config) -> None:
    config.addinivalue_line("markers", f"{PENDING}: Pending Scenario, excluded from every run until its ticket lands")
    config.addinivalue_line("markers", f"{ISSUE}(number): the ticket a Pending Scenario cites with @issue-<n>")


def pytest_bdd_apply_tag(tag: str, function: Callable[..., object]) -> bool | None:
    if issue := ISSUE_TAG.fullmatch(tag):
        pytest.mark.issue(int(issue.group(1)))(function)
        return True
    return None


def pytest_collection_modifyitems(config: pytest.Config, items: list[pytest.Item]) -> None:
    pending = [item for item in items if item.get_closest_marker(PENDING)]
    if pending:
        config.hook.pytest_deselected(items=pending)
        items[:] = [item for item in items if not item.get_closest_marker(PENDING)]
