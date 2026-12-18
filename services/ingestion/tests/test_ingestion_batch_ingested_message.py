# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json

import pytest
from support.contract import ingestion_batch_ingested_violations
from support.ingestion_batches import COMMIT, RAW_RECORDS, WORLD_CUP_2022, ingestion_batch
from support.raw_records import match_file

from ingestion.domain.open_data_schema import PASSED
from ingestion.domain.open_data_source import OpenDataFileKind
from ingestion.domain.raw_record import RawObject, RawRecordVersion
from ingestion.messaging.ingestion_batch_ingested_message import message_key, message_value

MATCH = 3857256
BATCH = ingestion_batch(1, match=MATCH, attempts=2)
THREE_SIXTY = RawRecordVersion(3, COMMIT, RawObject.of(b'[{"freeze_frame": []}]'), PASSED)


def test_keys_the_message_by_the_statsbomb_match() -> None:
    assert message_key(BATCH.ingest(RAW_RECORDS)) == b"3857256"


def test_encodes_the_batch_its_match_edition_commit_and_raw_record_versions() -> None:
    value = json.loads(message_value(BATCH.ingest({**RAW_RECORDS, OpenDataFileKind.THREE_SIXTY: THREE_SIXTY})))

    assert value == {
        "batch": "00000000-0000-0000-0000-000000000001",
        "match": MATCH,
        "competition": WORLD_CUP_2022.competition,
        "season": WORLD_CUP_2022.season,
        "commit": COMMIT,
        "rawRecords": {
            "events": {"id": str(match_file(OpenDataFileKind.EVENTS, MATCH).id), "version": 1},
            "lineups": {"id": str(match_file(OpenDataFileKind.LINEUPS, MATCH).id), "version": 2},
            "three-sixty": {"id": str(match_file(OpenDataFileKind.THREE_SIXTY, MATCH).id), "version": 3},
        },
    }


@pytest.mark.parametrize(
    "raw_records",
    [RAW_RECORDS, {**RAW_RECORDS, OpenDataFileKind.THREE_SIXTY: THREE_SIXTY}],
    ids=["without the 360", "with the 360"],
)
def test_the_value_keeps_the_contract(raw_records: dict[OpenDataFileKind, RawRecordVersion]) -> None:
    value = json.loads(message_value(BATCH.ingest(raw_records)))

    assert ingestion_batch_ingested_violations(value) == []
    assert ("three-sixty" in value["rawRecords"]) is (OpenDataFileKind.THREE_SIXTY in raw_records)


def test_the_contract_refuses_a_value_without_the_lineups() -> None:
    value = json.loads(message_value(BATCH.ingest(RAW_RECORDS)))
    del value["rawRecords"]["lineups"]

    assert ingestion_batch_ingested_violations(value) == ["'lineups' is a required property"]
