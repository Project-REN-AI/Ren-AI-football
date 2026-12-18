# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence

from ingestion.domain.edition import Edition
from ingestion.domain.open_data_source import (
    OpenDataFile,
    OpenDataFileKind,
    OpenDataFileMissingError,
    OpenDataUnavailableError,
)
from support import open_data_samples
from support.ingestion_batches import WORLD_CUP_2022


class FakeOpenDataSource:
    """In-memory OpenDataSource serving the files put in it, by commit; ``available`` False fails every read."""

    def __init__(self, *, available: bool = True) -> None:
        self._files: dict[tuple[str, OpenDataFile], bytes] = {}
        self._listed: dict[tuple[str, Edition], list[int]] = {}
        self.available = available

    def put(self, commit: str, file: OpenDataFile, content: bytes) -> None:
        self._files[commit, file] = content

    def put_competitions(self, commit: str, editions: Sequence[Edition]) -> None:
        """Serve, at ``commit``, the competitions file listing ``editions``, in the shape of its schema."""
        listed = open_data_samples.competitions(editions)
        self.put(commit, OpenDataFile.competitions(), open_data_samples.encoded(listed))

    def put_matches(self, commit: str, competition: int, season: int, matches: Sequence[int]) -> None:
        """Serve, at ``commit``, the matches file of the Edition listing ``matches``, and the competitions file
        listing every Edition whose matches it serves there, each in the shape of its schema."""
        edition = Edition(competition, season)
        self._listed[commit, edition] = list(matches)
        listed = open_data_samples.matches(edition, matches)
        self.put(commit, OpenDataFile.matches(edition), open_data_samples.encoded(listed))
        served = {file.edition for (at, file) in self._files if at == commit and file.edition is not None}
        self.put_competitions(commit, sorted(served, key=lambda e: (e.competition, e.season)))

    def put_match(
        self, commit: str, match: int, *, three_sixty: bool = True, edition: Edition = WORLD_CUP_2022
    ) -> None:
        """Serve, at ``commit``, the events and the lineups of ``match``, and its 360 unless ``three_sixty`` is
        False, each file in the shape of its schema and naming the Match, and list ``match`` in the matches file of
        ``edition`` unless it is listed there already."""
        listed = self._listed.get((commit, edition), [])
        if match not in listed:
            self.put_matches(commit, edition.competition, edition.season, [*listed, match])
        for kind, sample in open_data_samples.MATCH_FILES.items():
            if three_sixty or kind is not OpenDataFileKind.THREE_SIXTY:
                self.put(commit, OpenDataFile.of_match(kind, match), open_data_samples.encoded(sample(match)))

    def put_match_file(self, commit: str, kind: str, match: int, content: bytes) -> None:
        """Serve, at ``commit``, ``content`` as the file of ``kind``, ``events``, ``lineups`` or ``three-sixty``,
        of ``match``."""
        self.put(commit, OpenDataFile.of_match(OpenDataFileKind(kind), match), content)

    def read(self, commit: str, file: OpenDataFile) -> bytes:
        if not self.available:
            raise OpenDataUnavailableError(f"The fake Open Data is unavailable for {file}.")
        if (commit, file) not in self._files:
            raise OpenDataFileMissingError(commit, file)
        return self._files[commit, file]
