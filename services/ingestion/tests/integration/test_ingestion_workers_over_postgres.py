# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import itertools
import threading
from collections.abc import Iterator
from datetime import timedelta
from uuid import uuid4

import psycopg
import pytest
from psycopg import sql
from psycopg.conninfo import conninfo_to_dict, make_conninfo
from support.compose import compose_image
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, WORLD_CUP_2022
from support.open_data_samples import MATCH_FILES, SCHEMAS, encoded, matches
from support.polling import eventually
from testcontainers.community.postgres import PostgresContainer

from ingestion.adapters.clock import SystemClock
from ingestion.adapters.ingestion_metrics import IngestionMetrics
from ingestion.adapters.ingestion_workers import IngestionWorkers
from ingestion.domain.batch_ingestion import BatchIngestion
from ingestion.domain.ingestion_batch import IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter
from ingestion.domain.open_data_source import OpenDataFile, OpenDataFileKind, OpenDataFileMissingError
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.domain.raw_record_store import RawRecordFilter
from ingestion.persistence.migrations import migrate
from ingestion.persistence.postgres_ingestion_batch_queue import PostgresIngestionBatchQueue
from ingestion.telemetry import configure_telemetry

MATCHES = list(range(1, 21))
PAUSE = timedelta(milliseconds=20)
WITHIN = timedelta(seconds=30)


@pytest.fixture(scope="module")
def postgres() -> Iterator[PostgresContainer]:
    with PostgresContainer(compose_image("postgres"), driver=None) as container:
        yield container


@pytest.fixture
def database(postgres: PostgresContainer) -> str:
    name = f"ingestion_{uuid4().hex}"
    with psycopg.connect(postgres.get_connection_url(), autocommit=True) as connection:
        connection.execute(sql.SQL("CREATE DATABASE {}").format(sql.Identifier(name)))
    conninfo = make_conninfo(postgres.get_connection_url(), dbname=name)
    migrate(conninfo)
    return conninfo


class CountingOpenData:
    """OpenDataSource serving every file of a Match in the shape of its schema, with new bytes on every read, and no
    360 for odd Matches, so that a file read twice would keep a second version; the matches file of an Edition lists
    no Match and stays the same."""

    def __init__(self) -> None:
        self._reads = itertools.count(1)
        self._lock = threading.Lock()

    def read(self, commit: str, file: OpenDataFile) -> bytes:
        if file.edition is not None:
            return encoded(matches(file.edition, []))
        if file.kind is OpenDataFileKind.THREE_SIXTY and (file.match or 0) % 2:
            raise OpenDataFileMissingError(commit, file)
        with self._lock:
            read = next(self._reads)
        document = MATCH_FILES[file.kind](file.match or 0)
        document[0]["read"] = read
        return encoded(document)


class BlockingOpenData(CountingOpenData):
    """CountingOpenData whose first read waits until ``release`` is set."""

    def __init__(self) -> None:
        super().__init__()
        self.release = threading.Event()
        self._first = threading.Lock()

    def read(self, commit: str, file: OpenDataFile) -> bytes:
        if self._first.acquire(blocking=False):
            self.release.wait()
        return super().read(commit, file)


class Replica:
    """A replica of the service: its own PostgresIngestionBatchQueue at ``conninfo`` and ``count`` IngestionWorkers
    reading from ``open_data`` into the shared ``records`` and ``objects``."""

    def __init__(
        self,
        conninfo: str,
        open_data: CountingOpenData,
        objects: FakeRawObjectStore,
        records: FakeRawRecordStore,
        count: int = 2,
    ) -> None:
        self.batches = PostgresIngestionBatchQueue(conninfo, pool_size=count + 1)
        metrics = IngestionMetrics(configure_telemetry().meter_provider, self.batches)
        ingestion = BatchIngestion(self.batches, open_data, RawRecordKeeping(objects, records, SCHEMAS), SystemClock())
        self.workers = IngestionWorkers(ingestion, count, metrics, idle_pause=PAUSE)

    def close(self) -> None:
        self.workers.stop()
        self.batches.close()


@pytest.fixture
def replicas() -> Iterator[list[Replica]]:
    started: list[Replica] = []
    yield started
    for replica in started:
        replica.close()


def ingested(batches: PostgresIngestionBatchQueue) -> int:
    return batches.list(IngestionBatchFilter(state=IngestionBatchState.INGESTED), 0, 0).total


def versions_per_record(records: FakeRawRecordStore) -> list[int]:
    return [records.versions(record.id, 0, 50).total for record in records.list(RawRecordFilter(), 0, 500).items]


def transactions_idle_in(conninfo: str) -> int:
    database = conninfo_to_dict(conninfo)["dbname"]
    with psycopg.connect(conninfo) as connection:
        [(idle,)] = connection.execute(
            "SELECT count(*) FROM pg_stat_activity WHERE datname = %s AND state = 'idle in transaction'", (database,)
        ).fetchall()
    return int(idle)


def test_two_replicas_ingest_every_batch_once(database: str, replicas: list[Replica]) -> None:
    objects, records = FakeRawObjectStore(), FakeRawRecordStore()
    open_data = CountingOpenData()
    replicas.extend(Replica(database, open_data, objects, records) for _ in range(2))
    replicas[0].batches.plan(WORLD_CUP_2022, COMMIT, MATCHES)

    for replica in replicas:
        replica.workers.start()

    eventually(lambda: ingested(replicas[0].batches) == len(MATCHES), within=WITHIN, every=PAUSE)
    assert records.list(RawRecordFilter(), 0, 0).total == 2 * len(MATCHES) + len(MATCHES) // 2 + 1
    assert set(versions_per_record(records)) == {1}


def test_a_batch_whose_worker_died_is_ingested_by_another(database: str, replicas: list[Replica]) -> None:
    objects, records = FakeRawObjectStore(), FakeRawRecordStore()
    blocked = BlockingOpenData()
    dying = Replica(database, blocked, objects, records, count=1)
    replicas.append(dying)
    dying.batches.plan(WORLD_CUP_2022, COMMIT, [2])
    dying.workers.start()
    try:
        eventually(lambda: transactions_idle_in(database) == 1, within=WITHIN, every=PAUSE)
        with psycopg.connect(database, autocommit=True) as connection:
            connection.execute(
                "SELECT pg_terminate_backend(pid) FROM pg_stat_activity"
                " WHERE datname = current_database() AND state = 'idle in transaction'"
            )
        survivor = Replica(database, CountingOpenData(), objects, records, count=1)
        replicas.append(survivor)
        survivor.workers.start()

        eventually(lambda: ingested(survivor.batches) == 1, within=WITHIN, every=PAUSE)
        kept = versions_per_record(records)
    finally:
        blocked.release.set()

    assert kept == [1, 1, 1, 1]
