# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from ingestion.domain.open_data_source import OpenDataFile, OpenDataFileKind
from ingestion.domain.raw_record import STATSBOMB, RawObject, RawRecordKey
from support.ingestion_batches import EURO_2024, WORLD_CUP_2022

FIRST_CONTENT = b'[{"id": "first"}]'
SECOND_CONTENT = b'[{"id": "second"}]'
FIRST = RawObject.of(FIRST_CONTENT)
SECOND = RawObject.of(SECOND_CONTENT)
COMPETITIONS = RawRecordKey(STATSBOMB, OpenDataFile.competitions())
WORLD_CUP_MATCHES = RawRecordKey(STATSBOMB, OpenDataFile.matches(WORLD_CUP_2022))
EURO_MATCHES = RawRecordKey(STATSBOMB, OpenDataFile.matches(EURO_2024))


def match_file(kind: OpenDataFileKind, match: int) -> RawRecordKey:
    """The identity of the Raw Record of the ``kind`` file of ``match``."""
    return RawRecordKey(STATSBOMB, OpenDataFile.of_match(kind, match))
