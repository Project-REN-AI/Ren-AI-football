# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import timedelta

from ingestion.domain.clock import Clock
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchIngested
from ingestion.domain.ingestion_batch_queue import IngestionBatchQueue
from ingestion.domain.open_data_source import (
    OpenDataFile,
    OpenDataFileKind,
    OpenDataFileMissingError,
    OpenDataSource,
    OpenDataUnavailableError,
)
from ingestion.domain.raw_record import RawRecordVersion
from ingestion.domain.raw_record_keeping import RawRecordKeeping

_OPTIONAL_KINDS = frozenset({OpenDataFileKind.THREE_SIXTY})
_MATCH_FILE_ORDER = (OpenDataFileKind.EVENTS, OpenDataFileKind.LINEUPS, OpenDataFileKind.THREE_SIXTY)
MAX_ATTEMPTS = 3
FIRST_RETRY_DELAY = timedelta(minutes=1)


class BatchIngestion:
    """Ingests the Ingestion Batches of ``batches`` one at a time: reads the events, the lineups and the 360 of the
    Match from ``source`` at the batch commit and keeps them as Raw Records with ``raw_records``.

    An attempt the Open Data does not serve counts against ``max_attempts``: the batch waits ``first_retry_delay``
    after the first failed attempt, twice as long after each one more, by ``clock``, and the last one fails it."""

    def __init__(
        self,
        batches: IngestionBatchQueue,
        source: OpenDataSource,
        raw_records: RawRecordKeeping,
        clock: Clock,
        *,
        max_attempts: int = MAX_ATTEMPTS,
        first_retry_delay: timedelta = FIRST_RETRY_DELAY,
    ) -> None:
        if max_attempts < 1:
            raise ValueError(f"max_attempts must be at least 1, got {max_attempts}")
        self._batches = batches
        self._source = source
        self._raw_records = raw_records
        self._clock = clock
        self._max_attempts = max_attempts
        self._first_retry_delay = first_retry_delay

    def ingest_next(self) -> IngestionBatch | None:
        """Hold the next Ingestion Batch due now that no other caller holds, keep the files of its Match as Raw
        Records and keep the batch INGESTED, with its IngestionBatchIngested and the version of each file in the
        outbox, and return it; return ``None`` when no batch is due and free. A Match the Open Data has no 360 file
        for is ingested without it. A file outside the schema of its kind is kept all the same, with every other file
        of the Match, and the batch is kept REJECTED, with no event, for the first such file, in the order matches
        file of the Edition the batch came from, events, lineups, 360, naming the file and its first error.

        When the Open Data does not serve a file, even after the retries of ``source``, the batch is kept PENDING
        with one attempt more, the reason and the next attempt after the backoff, or FAILED with the reason on its
        last attempt. When the Open Data has no events or lineups file for the Match, the batch is kept FAILED with
        the reason at once. Let RawObjectUnavailableError through, leaving the batch as it was. Ingesting a batch
        again keeps no new version of a file whose content was already kept."""
        return self._batches.work_next(self._clock.now(), self._attempt)

    def _attempt(self, batch: IngestionBatch) -> IngestionBatch | IngestionBatchIngested:
        try:
            return self._ingest(batch)
        except OpenDataFileMissingError as missing:
            return batch.fail(str(missing))
        except OpenDataUnavailableError as unavailable:
            if batch.attempts + 1 >= self._max_attempts:
                return batch.fail(str(unavailable))
            return batch.retry(str(unavailable), self._clock.now() + self._first_retry_delay * 2**batch.attempts)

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
