# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
import os

import uvicorn

from ingestion.api.app import create_app
from ingestion.config import load_config
from ingestion.persistence.migrations import migrate
from ingestion.persistence.postgres_ingestion_batch_queue import PostgresIngestionBatchQueue
from ingestion.telemetry import configure_telemetry

_logger = logging.getLogger(__name__)


def main() -> None:
    """Load the configuration, refusing to start if it is invalid, migrate the Postgres database the libpq ``PG*``
    variables name, and serve the application on ``HOST`` (``127.0.0.1`` when unset) and ``PORT`` (``8000`` when
    unset), writing only the service's JSON log lines to stdout."""
    telemetry = configure_telemetry()
    config = load_config()
    applied = migrate("")
    _logger.info(
        "ingestion configured",
        extra={"open_data.commit": config.open_data_commit, "editions": len(config.editions), "migrations": applied},
    )
    batches = PostgresIngestionBatchQueue()
    uvicorn.run(
        create_app(telemetry, batches, [batches]),
        host=os.environ.get("HOST", "127.0.0.1"),
        port=int(os.environ.get("PORT", "8000")),
        log_config=None,
        access_log=False,
    )


if __name__ == "__main__":
    main()
