# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import os
import shutil
import subprocess
import sys
from pathlib import Path

from support.ruff import SERVICE_ROOT

COVERAGE = [sys.executable, "-m", "coverage"]


def lcov_report(project: Path, sources: dict[str, str], script: str) -> str:
    """Collect coverage of ``script`` as the C2 does, with the service's coverage configuration, and return the LCOV.

    ``project`` is an empty directory that receives the service's ``pyproject.toml`` and ``sources`` (paths relative
    to the service root); ``script`` runs there with ``src`` first on the import path.
    """
    shutil.copy(SERVICE_ROOT / "pyproject.toml", project / "pyproject.toml")
    for path, source in {**sources, "run.py": script}.items():
        (project / path).parent.mkdir(parents=True, exist_ok=True)
        (project / path).write_text(source)
    env = {name: value for name, value in os.environ.items() if not name.startswith("COVERAGE_")}
    env["PYTHONPATH"] = str(project / "src")
    for command in (["run", "run.py"], ["combine"], ["lcov", "-o", "lcov.info"]):
        subprocess.run([*COVERAGE, *command], cwd=project, env=env, check=True, capture_output=True)
    return (project / "lcov.info").read_text()
