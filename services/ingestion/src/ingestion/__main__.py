# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
import os
import socket

import uvicorn

from ingestion.adapters.http_open_data_source import OPEN_DATA_URL, HttpOpenDataSource
from ingestion.api.app import create_app, create_management_app
from ingestion.api.ports import PortDispatcher
from ingestion.config import load_config
from ingestion.domain.edition_planning import EditionPlanning
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.persistence.migrations import migrate
from ingestion.persistence.minio_raw_object_store import MinioRawObjectStore
from ingestion.persistence.mongo_raw_record_store import MongoRawRecordStore
from ingestion.persistence.postgres_ingestion_batch_queue import PostgresIngestionBatchQueue
from ingestion.telemetry import configure_telemetry

_logger = logging.getLogger(__name__)


def main() -> None:
    """Load the configuration, refusing to start if it is invalid, migrate the Postgres database the libpq ``PG*``
    variables name, create the indexes of the MongoDB database ``MONGODB_URL`` names, keep the bytes of the Raw
    Records in the ``MINIO_BUCKET`` bucket (``raw-records`` when unset) of the MinIO at ``MINIO_ENDPOINT`` with
    ``MINIO_ACCESS_KEY`` and ``MINIO_SECRET_KEY``, and serve, on ``HOST`` (``127.0.0.1`` when unset), the read API
    on ``PORT`` (``8000`` when unset) and the management API on ``MANAGEMENT_PORT`` (``8001`` when unset), reading
    the Open Data from ``OPEN_DATA_URL`` (``raw.githubusercontent.com`` when unset) and writing only the service's
    JSON log lines to stdout."""
    telemetry = configure_telemetry()
    config = load_config()
    applied = migrate("")
    _logger.info(
        "ingestion configured",
        extra={"open_data.commit": config.open_data_commit, "editions": len(config.editions), "migrations": applied},
    )
    batches = PostgresIngestionBatchQueue()
    raw_records = MongoRawRecordStore(os.environ["MONGODB_URL"])
    raw_records.create_indexes()
    raw_objects = MinioRawObjectStore(
        os.environ["MINIO_ENDPOINT"],
        os.environ["MINIO_ACCESS_KEY"],
        os.environ["MINIO_SECRET_KEY"],
        os.environ.get("MINIO_BUCKET") or "raw-records",
    )
    planning = EditionPlanning(
        config.open_data_commit,
        config.editions,
        HttpOpenDataSource(os.environ.get("OPEN_DATA_URL") or OPEN_DATA_URL),
        batches,
        RawRecordKeeping(raw_objects, raw_records),
    )
    host = os.environ.get("HOST", "127.0.0.1")
    public = socket.create_server((host, int(os.environ.get("PORT", "8000"))))
    management = socket.create_server((host, int(os.environ.get("MANAGEMENT_PORT", "8001"))))
    app = create_app(telemetry, batches, raw_records, raw_objects)
    dispatcher = PortDispatcher(
        {
            public.getsockname()[1]: app,
            management.getsockname()[1]: create_management_app(telemetry, planning),
        },
        app,
    )
    uvicorn.Server(uvicorn.Config(dispatcher, log_config=None, access_log=False)).run(sockets=[public, management])


if __name__ == "__main__":
    main()
