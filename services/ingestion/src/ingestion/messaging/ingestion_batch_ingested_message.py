# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json

from ingestion.domain.ingestion_batch import IngestionBatchIngested
from ingestion.domain.open_data_source import OpenDataFile
from ingestion.domain.raw_record import STATSBOMB, RawRecordKey

INGESTION_BATCH_INGESTED_TOPIC = "ingestion.batch.ingested"


def message_key(event: IngestionBatchIngested) -> bytes:
    """The key of the message of ``event``: its StatsBomb Match id in decimal, so every event of a Match keeps its
    order in one partition."""
    return str(event.batch.match).encode()


def message_value(event: IngestionBatchIngested) -> bytes:
    """The value of the message of ``event``, a JSON document as
    ``contracts/ingestion/ingestion-batch-ingested.schema.json`` defines it."""
    batch = event.batch
    document = {
        "batch": str(batch.id),
        "match": batch.match,
        "competition": batch.edition.competition,
        "season": batch.edition.season,
        "commit": batch.commit,
        "rawRecords": {
            kind.value: {
                "id": str(RawRecordKey(STATSBOMB, OpenDataFile.of_match(kind, batch.match)).id),
                "version": version.number,
            }
            for kind, version in sorted(event.raw_records.items())
        },
    }
    return json.dumps(document).encode()
