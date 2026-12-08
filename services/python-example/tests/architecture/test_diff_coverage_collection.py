# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from pathlib import Path

from support.coverage import lcov_report

PACKAGE = "src/python_example"
EMPTY_PACKAGE = {f"{PACKAGE}/__init__.py": ""}


def test_reports_a_production_module_that_no_test_imports(tmp_path: Path) -> None:
    sources = {**EMPTY_PACKAGE, f"{PACKAGE}/untested.py": "ANSWER = 42\n"}

    report = lcov_report(tmp_path, sources, script="")

    assert f"SF:{PACKAGE}/untested.py\nDA:1,0\n" in report


def test_reports_a_production_module_in_a_directory_without_init(tmp_path: Path) -> None:
    sources = {**EMPTY_PACKAGE, f"{PACKAGE}/namespace/untested.py": "ANSWER = 42\n"}

    report = lcov_report(tmp_path, sources, script="")

    assert f"SF:{PACKAGE}/namespace/untested.py\nDA:1,0\n" in report


def test_counts_a_line_marked_with_an_exclusion_comment(tmp_path: Path) -> None:
    excluded = "def answer() -> int:\n    return 42  # pragma: no cover\n"
    sources = {**EMPTY_PACKAGE, f"{PACKAGE}/excluded.py": excluded}

    report = lcov_report(tmp_path, sources, script="import python_example.excluded\n")

    assert f"SF:{PACKAGE}/excluded.py\nDA:1,1\nDA:2,0\n" in report


def test_counts_a_line_run_only_by_a_python_subprocess(tmp_path: Path) -> None:
    sources = {**EMPTY_PACKAGE, f"{PACKAGE}/child.py": "ANSWER = 42\n"}
    script = (
        "import subprocess, sys\n\nsubprocess.run([sys.executable, '-c', 'import python_example.child'], check=True)\n"
    )

    report = lcov_report(tmp_path, sources, script=script)

    assert f"SF:{PACKAGE}/child.py\nDA:1,1\n" in report
