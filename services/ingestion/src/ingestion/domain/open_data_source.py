# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from dataclasses import dataclass
from enum import StrEnum
from typing import Protocol

from ingestion.domain.edition import Edition


class OpenDataFileKind(StrEnum):
    COMPETITIONS = "competitions"
    MATCHES = "matches"
    EVENTS = "events"
    LINEUPS = "lineups"
    THREE_SIXTY = "three-sixty"


@dataclass(frozen=True)
class OpenDataFile:
    """One file of the StatsBomb Open Data: its kind and the StatsBomb ids that name it, none for the competitions,
    the competition and the season for the matches of an Edition, the Match for the files of a Match."""

    kind: OpenDataFileKind
    ids: tuple[int, ...] = ()

    @classmethod
    def competitions(cls) -> "OpenDataFile":
        return cls(OpenDataFileKind.COMPETITIONS)

    @classmethod
    def matches(cls, edition: Edition) -> "OpenDataFile":
        return cls(OpenDataFileKind.MATCHES, (edition.competition, edition.season))

    @classmethod
    def of_match(cls, kind: OpenDataFileKind, match: int) -> "OpenDataFile":
        return cls(kind, (match,))


class OpenDataFileMissingError(Exception):
    """The Open Data has no such file at the commit: an absence, never retried."""

    def __init__(self, commit: str, file: OpenDataFile) -> None:
        super().__init__(f"The Open Data has no {file.kind} file {file.ids} at commit {commit}.")
        self.commit = commit
        self.file = file


class OpenDataUnavailableError(Exception):
    """The Open Data did not serve the file, even after the retries: a failure, distinct from an absence."""


class OpenDataSource(Protocol):
    """Port that reads the files of the StatsBomb Open Data at a commit."""

    def read(self, commit: str, file: OpenDataFile) -> bytes:
        """Return the bytes of ``file`` at ``commit`` exactly as served; raise OpenDataFileMissingError if the Open
        Data has no such file there, and OpenDataUnavailableError if it could not serve it."""
