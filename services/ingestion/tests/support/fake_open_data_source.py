# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
from collections.abc import Sequence

from ingestion.domain.edition import Edition
from ingestion.domain.open_data_source import (
    OpenDataFile,
    OpenDataFileKind,
    OpenDataFileMissingError,
    OpenDataUnavailableError,
)


class FakeOpenDataSource:
    """In-memory OpenDataSource serving the files put in it, by commit; ``available`` False fails every read."""

    def __init__(self, *, available: bool = True) -> None:
        self._files: dict[tuple[str, OpenDataFile], bytes] = {}
        self.available = available

    def put(self, commit: str, file: OpenDataFile, content: bytes) -> None:
        self._files[commit, file] = content

    def put_competitions(self, commit: str, editions: Sequence[Edition]) -> None:
        """Serve, at ``commit``, the competitions file listing ``editions``."""
        listed = [{"competition_id": edition.competition, "season_id": edition.season} for edition in editions]
        self.put(commit, OpenDataFile.competitions(), json.dumps(listed).encode())

    def put_matches(self, commit: str, competition: int, season: int, matches: Sequence[int]) -> None:
        """Serve, at ``commit``, the matches file of the Edition listing ``matches``, and the competitions file
        listing every Edition whose matches it serves there."""
        edition = Edition(competition, season)
        listed = [{"match_id": match, "competition": {"competition_id": competition}} for match in matches]
        self.put(commit, OpenDataFile.matches(edition), json.dumps(listed).encode())
        served = {file.edition for (at, file) in self._files if at == commit and file.edition is not None}
        self.put_competitions(commit, sorted(served, key=lambda e: (e.competition, e.season)))

    def put_match(self, commit: str, match: int, *, three_sixty: bool = True) -> None:
        """Serve, at ``commit``, the events and the lineups of ``match``, and its 360 unless ``three_sixty`` is
        False, each file naming its kind and the Match."""
        kinds = [OpenDataFileKind.EVENTS, OpenDataFileKind.LINEUPS]
        if three_sixty:
            kinds.append(OpenDataFileKind.THREE_SIXTY)
        for kind in kinds:
            self.put(commit, OpenDataFile.of_match(kind, match), json.dumps([{kind.value: match}]).encode())

    def read(self, commit: str, file: OpenDataFile) -> bytes:
        if not self.available:
            raise OpenDataUnavailableError(f"The fake Open Data is unavailable for {file}.")
        if (commit, file) not in self._files:
            raise OpenDataFileMissingError(commit, file)
        return self._files[commit, file]
