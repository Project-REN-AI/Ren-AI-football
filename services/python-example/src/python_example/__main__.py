# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import os

import uvicorn


def main() -> None:
    """Serve the application on ``HOST`` (``127.0.0.1`` when unset) and ``PORT`` (``8000`` when unset).

    Uvicorn leaves logging to the application, so every line is the service's JSON log, and writes no access log
    of its own: the application already writes one.
    """
    uvicorn.run(
        "python_example.api.app:create_app",
        factory=True,
        host=os.environ.get("HOST", "127.0.0.1"),
        port=int(os.environ.get("PORT", "8000")),
        log_config=None,
        access_log=False,
    )


if __name__ == "__main__":
    main()
