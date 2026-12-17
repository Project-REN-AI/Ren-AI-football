# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable, Mapping

import pytest

from ingestion.domain.edition import Edition
from ingestion.domain.open_data_source import (
    OpenDataFile,
    OpenDataFileKind,
    OpenDataFileMissingError,
    OpenDataSource,
    OpenDataUnavailableError,
)
from support.ingestion_batches import COMMIT, NEXT_COMMIT, WORLD_CUP_2022

SourceServing = Callable[[Mapping[tuple[str, OpenDataFile], bytes]], OpenDataSource]
MATCHES = OpenDataFile.matches(WORLD_CUP_2022)
EVENTS = OpenDataFile.of_match(OpenDataFileKind.EVENTS, 3857256)
CONTENT = b'[{"match_id": 3857256, "home_team": {"home_team_name": "Argentina"}}]\n  '


class OpenDataSourceContract:
    """Behaviour every OpenDataSource keeps; a subclass named ``Test*`` provides the ``source_serving`` fixture, which
    returns a source serving exactly the given files by commit, and the ``unavailable_source`` fixture, a source that
    cannot serve any file."""

    def test_reads_the_file_at_the_commit_byte_for_byte(self, source_serving: SourceServing) -> None:
        source = source_serving({(COMMIT, MATCHES): CONTENT, (NEXT_COMMIT, MATCHES): b"[]"})

        assert (source.read(COMMIT, MATCHES), source.read(NEXT_COMMIT, MATCHES)) == (CONTENT, b"[]")

    def test_tells_a_file_from_another_of_another_kind_or_edition(self, source_serving: SourceServing) -> None:
        other_edition = OpenDataFile.matches(Edition(55, 282))
        source = source_serving({(COMMIT, MATCHES): b"[1]", (COMMIT, EVENTS): b"[2]", (COMMIT, other_edition): b"[3]"})

        assert [source.read(COMMIT, file) for file in (MATCHES, EVENTS, other_edition)] == [b"[1]", b"[2]", b"[3]"]

    @pytest.mark.parametrize(
        ("commit", "file"),
        [(NEXT_COMMIT, MATCHES), (COMMIT, OpenDataFile.of_match(OpenDataFileKind.THREE_SIXTY, 3857256))],
        ids=["at another commit", "another file"],
    )
    def test_a_file_the_open_data_lacks_is_missing(
        self, source_serving: SourceServing, commit: str, file: OpenDataFile
    ) -> None:
        source = source_serving({(COMMIT, MATCHES): CONTENT})

        with pytest.raises(OpenDataFileMissingError) as missing:
            source.read(commit, file)

        assert (missing.value.commit, missing.value.file) == (commit, file)

    def test_an_unavailable_open_data_fails_instead_of_missing(self, unavailable_source: OpenDataSource) -> None:
        with pytest.raises(OpenDataUnavailableError):
            unavailable_source.read(COMMIT, MATCHES)
