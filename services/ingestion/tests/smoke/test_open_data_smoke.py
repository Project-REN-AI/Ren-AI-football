# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest

from ingestion.adapters.http_open_data_source import HttpOpenDataSource
from ingestion.config import load_config, load_open_data_schemas
from ingestion.domain.edition import Edition
from ingestion.domain.open_data_schema import PASSED
from ingestion.domain.open_data_source import MATCH_FILE_KINDS, OpenDataFile

EURO_2020 = Edition(55, 43)
UKRAINE_NORTH_MACEDONIA = 3788758
KNOWN_FILES = [
    OpenDataFile.competitions(),
    OpenDataFile.matches(EURO_2020),
    *(OpenDataFile.of_match(kind, UKRAINE_NORTH_MACEDONIA) for kind in sorted(MATCH_FILE_KINDS)),
]


@pytest.mark.parametrize("file", KNOWN_FILES, ids=[file.kind.value for file in KNOWN_FILES])
def test_the_open_data_at_the_configured_commit_passes_the_schemas(file: OpenDataFile) -> None:
    config = load_config()
    source = HttpOpenDataSource()

    content = source.read(config.open_data_commit, file)

    assert load_open_data_schemas().validate(file.kind, content) == PASSED
