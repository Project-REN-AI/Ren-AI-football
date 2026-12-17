# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
import random
import time
from collections.abc import Callable
from datetime import timedelta

import httpx2

from ingestion.domain.open_data_source import (
    OpenDataFile,
    OpenDataFileKind,
    OpenDataFileMissingError,
    OpenDataUnavailableError,
)

OPEN_DATA_URL = "https://raw.githubusercontent.com/statsbomb/open-data"
ATTEMPTS = 4
FIRST_BACKOFF = timedelta(milliseconds=500)
TIMEOUT = timedelta(seconds=30)

_logger = logging.getLogger(__name__)


def open_data_path(file: OpenDataFile) -> str:
    """The path of ``file`` under a commit of the ``statsbomb/open-data`` repository."""
    if file.kind is OpenDataFileKind.COMPETITIONS:
        return "data/competitions.json"
    return f"data/{file.kind}/{'/'.join(str(part) for part in file.ids)}.json"


class HttpOpenDataSource:
    """OpenDataSource over HTTP, reading ``<base_url>/<commit>/<path>`` as ``raw.githubusercontent.com`` serves the
    ``statsbomb/open-data`` repository.

    A timeout or any other failure of the request, such as a transport error or a body that does not decode, and a
    ``5xx`` are tried again, up to ``attempts`` tries in all, after a backoff that doubles from ``first_backoff``
    with full jitter: each pause is ``jitter()`` times the backoff, ``jitter`` drawing from ``[0, 1)``.
    The status is classified before the body is read: a ``404`` is an absence and any other ``4xx`` a failure,
    neither tried again, whatever the body. No token bucket nor circuit
    breaker: GitHub publishes no quota for raw files.
    """

    def __init__(
        self,
        base_url: str = OPEN_DATA_URL,
        *,
        attempts: int = ATTEMPTS,
        first_backoff: timedelta = FIRST_BACKOFF,
        timeout: timedelta = TIMEOUT,
        sleep: Callable[[float], None] = time.sleep,
        jitter: Callable[[], float] = random.random,
    ) -> None:
        if attempts < 1:
            raise ValueError(f"attempts must be at least 1, got {attempts}")
        self._base_url = base_url.rstrip("/")
        self._attempts = attempts
        self._first_backoff = first_backoff
        self._timeout = timeout.total_seconds()
        self._sleep = sleep
        self._jitter = jitter

    def read(self, commit: str, file: OpenDataFile) -> bytes:
        url = f"{self._base_url}/{commit}/{open_data_path(file)}"
        failure = ""
        for attempt in range(1, self._attempts + 1):
            if attempt > 1:
                self._sleep(self._jitter() * self._first_backoff.total_seconds() * 2 ** (attempt - 2))
            try:
                with httpx2.stream("GET", url, timeout=self._timeout) as response:
                    if response.status_code == httpx2.codes.NOT_FOUND:
                        raise OpenDataFileMissingError(commit, file)
                    if response.is_success:
                        return response.read()
                    failure = f"answered {response.status_code}"
                    if not response.is_server_error:
                        break
            except httpx2.RequestError as error:
                failure = f"{type(error).__name__}: {error}"
            _logger.warning(
                "open data read failed",
                extra={"url.full": url, "open_data.attempt": attempt, "error.type": failure},
            )
        raise OpenDataUnavailableError(f"The Open Data did not serve {url}: {failure}.")
