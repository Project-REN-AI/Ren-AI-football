# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from ingestion.domain.clock import Clock
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchIngested
from ingestion.domain.ingestion_batch_queue import IngestionBatchQueue
from ingestion.domain.open_data_source import OpenDataFile, OpenDataFileKind, OpenDataFileMissingError, OpenDataSource
from ingestion.domain.raw_record import RawRecordVersion
from ingestion.domain.raw_record_keeping import RawRecordKeeping

_OPTIONAL_KINDS = frozenset({OpenDataFileKind.THREE_SIXTY})
_MATCH_FILE_ORDER = (OpenDataFileKind.EVENTS, OpenDataFileKind.LINEUPS, OpenDataFileKind.THREE_SIXTY)


class BatchIngestion:
    """Ingests the Ingestion Batches of ``batches`` one at a time: reads the events, the lineups and the 360 of the
    Match from ``source`` at the batch commit and keeps them as Raw Records with ``raw_records``."""

    def __init__(
        self, batches: IngestionBatchQueue, source: OpenDataSource, raw_records: RawRecordKeeping, clock: Clock
    ) -> None:
        self._batches = batches
        self._source = source
        self._raw_records = raw_records
        self._clock = clock

    def ingest_next(self) -> IngestionBatch | None:
        """Hold the next Ingestion Batch due now that no other caller holds, keep the files of its Match as Raw
        Records and keep the batch INGESTED, with its IngestionBatchIngested and the version of each file in the
        outbox, and return it; return ``None`` when no batch is due and free. A Match the Open Data has no 360 file
        for is ingested without it. A file outside the schema of its kind is kept all the same, with every other file
        of the Match, and the batch is kept REJECTED, with no event, for the first such file, in the order matches
        file of the Edition the batch came from, events, lineups, 360, naming the file and its first error.

        Let OpenDataFileMissingError of the events or the lineups, OpenDataUnavailableError and
        RawObjectUnavailableError through, leaving the batch as it was. Ingesting a batch again keeps no new version
        of a file whose content was already kept."""
        return self._batches.work_next(self._clock.now(), self._ingest)

    def _ingest(self, batch: IngestionBatch) -> IngestionBatch | IngestionBatchIngested:
        rejection: str | None = None
        versions: dict[OpenDataFileKind, RawRecordVersion] = {}
        files = (
            OpenDataFile.matches(batch.edition),
            *(OpenDataFile.of_match(kind, batch.match) for kind in _MATCH_FILE_ORDER),
        )
        for file in files:
            try:
                content = self._source.read(batch.commit, file)
            except OpenDataFileMissingError:
                if file.kind in _OPTIONAL_KINDS:
                    continue
                raise
            version = self._raw_records.keep(file, batch.commit, content)
            if file.kind is not OpenDataFileKind.MATCHES:
                versions[file.kind] = version
            if rejection is None and version.validation.error is not None:
                rejection = f"{_described(file, batch)} breaks its schema at {version.validation.error}"
        if rejection is not None:
            return batch.reject(rejection)
        return batch.ingest(versions)


def _described(file: OpenDataFile, batch: IngestionBatch) -> str:
    if file.kind is OpenDataFileKind.MATCHES:
        return f"The matches file of competition {batch.edition.competition} season {batch.edition.season}"
    return f"The {file.kind} file of the Match {batch.match}"
