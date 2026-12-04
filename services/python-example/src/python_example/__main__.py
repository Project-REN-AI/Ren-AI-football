# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import os

import uvicorn


def main() -> None:
    """Serve the application on ``HOST`` (``127.0.0.1`` when unset) and ``PORT`` (``8000`` when unset), writing only
    the service's JSON log lines to stdout."""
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
