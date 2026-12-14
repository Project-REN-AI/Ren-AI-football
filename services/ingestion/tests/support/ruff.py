# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
import subprocess
import sys
from pathlib import Path

SERVICE_ROOT = Path(__file__).parents[2]
RUFF_BANNED_API = [sys.executable, "-m", "ruff", "check", "--no-cache", "--select", "TID251", "--output-format", "json"]


def banned_api_findings(path: str, source: str) -> list[str]:
    """Return the messages of Ruff's banned-api rule for ``source`` linted as the service file at ``path``."""
    result = subprocess.run(
        [*RUFF_BANNED_API, "--stdin-filename", path, "-"],
        input=source,
        cwd=SERVICE_ROOT,
        capture_output=True,
        text=True,
        check=False,
    )
    return [finding["message"] for finding in json.loads(result.stdout)]
