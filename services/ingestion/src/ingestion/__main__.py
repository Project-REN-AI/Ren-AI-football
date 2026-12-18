# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
import os
import signal
import socket
from types import FrameType
from typing import NoReturn

import uvicorn

from ingestion.adapters.clock import SystemClock
from ingestion.adapters.http_open_data_source import OPEN_DATA_URL, HttpOpenDataSource
from ingestion.adapters.ingestion_metrics import IngestionMetrics, MeteredOpenDataSource
from ingestion.adapters.ingestion_workers import IngestionWorkers
from ingestion.adapters.outbox_relay_loop import OutboxRelayLoop
from ingestion.api.app import create_app, create_management_app
from ingestion.api.ports import PortDispatcher
from ingestion.config import load_config, load_open_data_schemas
from ingestion.domain.batch_ingestion import BatchIngestion
from ingestion.domain.edition_planning import EditionPlanning
from ingestion.domain.outbox_relay import OutboxRelay
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.messaging.kafka_event_publisher import KafkaEventPublisher
from ingestion.persistence.migrations import migrate
from ingestion.persistence.minio_raw_object_store import MinioRawObjectStore
from ingestion.persistence.mongo_raw_record_store import MongoRawRecordStore
from ingestion.persistence.postgres_ingestion_batch_queue import PostgresIngestionBatchQueue
from ingestion.telemetry import configure_telemetry

_logger = logging.getLogger(__name__)


def main() -> None:
    """Load the configuration and the JSON Schemas of the Open Data files from ``OPEN_DATA_SCHEMAS_DIR``,
    refusing to start if either is invalid, migrate the Postgres database the libpq ``PG*``
    variables name, create the indexes of the MongoDB database ``MONGODB_URL`` names, keep the bytes of the Raw
    Records in the ``MINIO_BUCKET`` bucket (``raw-records`` when unset) of the MinIO at ``MINIO_ENDPOINT`` with
    ``MINIO_ACCESS_KEY`` and ``MINIO_SECRET_KEY``, and serve, on ``HOST`` (``127.0.0.1`` when unset), the read API
    on ``PORT`` (``8000`` when unset) and the management API, which plans and reopens the Ingestion Batches, on
    ``MANAGEMENT_PORT`` (``8001`` when unset), reading the Open Data from ``OPEN_DATA_URL``
    (``raw.githubusercontent.com`` when unset) and writing only the service's JSON log lines to stdout. While it
    serves, the ``workers`` of the configuration ingest the Ingestion Batches due, over at most
    ``database_pool_size`` connections to Postgres shared with the APIs, and a relay publishes the events of the
    outbox, over one more connection of its own, to the Kafka at ``KAFKA_BOOTSTRAP_SERVERS`` (``127.0.0.1:9092``
    when unset), which neither readiness nor the APIs wait on; on SIGTERM the server stops, each worker finishes
    the batch it holds and the relay the events it holds, whatever SIGTERM follows, and the service exits with
    ``0``."""
    telemetry = configure_telemetry()
    config = load_config()
    schemas = load_open_data_schemas()
    applied = migrate("")
    _logger.info(
        "ingestion configured",
        extra={"open_data.commit": config.open_data_commit, "editions": len(config.editions), "migrations": applied},
    )
    batches = PostgresIngestionBatchQueue(
        pool_size=config.database_pool_size, tracer_provider=telemetry.tracer_provider
    )
    metrics = IngestionMetrics(telemetry.meter_provider, batches)
    raw_records = MongoRawRecordStore(os.environ["MONGODB_URL"])
    raw_records.create_indexes()
    raw_objects = MinioRawObjectStore(
        os.environ["MINIO_ENDPOINT"],
        os.environ["MINIO_ACCESS_KEY"],
        os.environ["MINIO_SECRET_KEY"],
        os.environ.get("MINIO_BUCKET") or "raw-records",
    )
    source = MeteredOpenDataSource(HttpOpenDataSource(os.environ.get("OPEN_DATA_URL") or OPEN_DATA_URL), metrics)
    keeping = RawRecordKeeping(raw_objects, raw_records, schemas)
    planning = EditionPlanning(config.open_data_commit, config.editions, source, batches, keeping)
    workers = IngestionWorkers(BatchIngestion(batches, source, keeping, SystemClock()), config.workers, metrics)
    publisher = KafkaEventPublisher(os.environ.get("KAFKA_BOOTSTRAP_SERVERS") or "127.0.0.1:9092")
    outbox = PostgresIngestionBatchQueue(pool_size=1, tracer_provider=telemetry.tracer_provider)
    relay = OutboxRelayLoop(OutboxRelay(outbox, publisher))
    host = os.environ.get("HOST", "127.0.0.1")
    public = socket.create_server((host, int(os.environ.get("PORT", "8000"))))
    management = socket.create_server((host, int(os.environ.get("MANAGEMENT_PORT", "8001"))))
    app = create_app(telemetry, batches, raw_records, keeping)
    dispatcher = PortDispatcher(
        {
            public.getsockname()[1]: app,
            management.getsockname()[1]: create_management_app(telemetry, planning, batches),
        },
        app,
    )
    try:
        signal.signal(signal.SIGTERM, _exit_after_the_server)
        workers.start()
        relay.start()
        uvicorn.Server(uvicorn.Config(dispatcher, log_config=None, access_log=False)).run(sockets=[public, management])
    finally:
        workers.stop()
        relay.stop()
        publisher.close()
        outbox.close()
        batches.close()


def _exit_after_the_server(_signal: int, _frame: FrameType | None) -> NoReturn:
    # uvicorn restores this handler once it shuts down and raises the captured SIGTERM again:
    # https://github.com/encode/uvicorn/blob/0.56.0/uvicorn/server.py
    signal.signal(signal.SIGTERM, signal.SIG_IGN)
    raise SystemExit(0)


if __name__ == "__main__":
    main()
