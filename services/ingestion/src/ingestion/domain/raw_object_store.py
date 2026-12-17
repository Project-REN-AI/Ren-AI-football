# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from typing import Protocol

from ingestion.domain.raw_record import RawObject


class RawObjectNotFoundError(Exception):
    """The object store keeps no object under the key."""


class RawObjectUnavailableError(Exception):
    """The object store did not answer: a failure, distinct from an absence."""


class RawObjectStore(Protocol):
    """Port that keeps the bytes of the Raw Records, each under the hex SHA-256 of the bytes."""

    def put(self, content: bytes) -> RawObject:
        """Keep ``content`` under the key ``RawObject.of(content)`` names and return that object; keeping the same
        bytes again keeps one object. Raise RawObjectUnavailableError if the store did not answer."""

    def get(self, key: str) -> bytes:
        """Return the bytes kept under ``key`` exactly as kept; raise RawObjectNotFoundError if none are, and
        RawObjectUnavailableError if the store did not answer."""
