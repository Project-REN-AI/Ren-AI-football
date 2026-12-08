# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import ast
from dataclasses import dataclass
from pathlib import Path

import pytest

SERVICE_ROOT = Path(__file__).parents[2]
ACCEPTANCE = "acceptance"
ENTRY_POINT = "python_example.api.app"
ENTRY_POINT_NAMES = frozenset({"create_app"})
DYNAMIC_IMPORT_MODULES = frozenset({"importlib", "runpy"})
DYNAMIC_IMPORT_BUILTIN = "__import__"
PRODUCTION_PACKAGE = "python_example"
FAKE_PREFIX = "Fake"
SERVICE_LAYOUT = {
    "src/python_example/__init__.py": "",
    "src/python_example/api/app.py": "",
    "src/python_example/domain/greeting.py": "",
    "tests/support/fakes.py": "",
    "conftest.py": "",
}


@dataclass(frozen=True)
class AcceptanceImport:
    file: str
    line: int
    module: str


def find_imports_past_the_public_edge(service_root: Path) -> list[AcceptanceImport]:
    service_modules = _service_top_level_modules(service_root)
    return [
        AcceptanceImport(path.relative_to(service_root).as_posix(), node.lineno, module)
        for path in sorted((service_root / ACCEPTANCE).rglob("*.py"))
        for node in ast.walk(ast.parse(path.read_text()))
        if isinstance(node, ast.Import | ast.ImportFrom | ast.Name)
        for module in _modules_past_the_edge(node, service_modules)
    ]


def _service_top_level_modules(service_root: Path) -> frozenset[str]:
    candidates = [*service_root.iterdir(), *(service_root / "src").iterdir()]
    return frozenset(
        path.stem
        for path in candidates
        if not path.name.startswith((".", "_")) and path.name != ACCEPTANCE and (path.is_dir() or path.suffix == ".py")
    )


def _modules_past_the_edge(node: ast.Import | ast.ImportFrom | ast.Name, service_modules: frozenset[str]) -> list[str]:
    if isinstance(node, ast.Name) and node.id == DYNAMIC_IMPORT_BUILTIN:
        return [DYNAMIC_IMPORT_BUILTIN]
    if isinstance(node, ast.Import):
        return [
            alias.name
            for alias in node.names
            if _is_service_module(alias.name, service_modules | DYNAMIC_IMPORT_MODULES)
        ]
    if isinstance(node, ast.ImportFrom) and node.level == 0 and node.module:
        if _is_service_module(node.module, DYNAMIC_IMPORT_MODULES):
            return [node.module]
        if not _is_service_module(node.module, service_modules):
            return []
        if node.module == ENTRY_POINT and all(alias.name in ENTRY_POINT_NAMES for alias in node.names):
            return []
        imports_only_fakes = all(alias.name.startswith(FAKE_PREFIX) for alias in node.names)
        if imports_only_fakes and node.module.split(".")[0] != PRODUCTION_PACKAGE:
            return []
        return [node.module]
    return []


def _is_service_module(module: str, service_modules: frozenset[str]) -> bool:
    return module.split(".")[0] in service_modules


def write_service(root: Path, acceptance_steps: str) -> Path:
    for relative_path, source in {**SERVICE_LAYOUT, "acceptance/test_steps.py": acceptance_steps}.items():
        path = root / relative_path
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
    return root


@pytest.mark.parametrize(
    ("source", "modules"),
    [
        ("from python_example.domain.greeting import greet\n", ["python_example.domain.greeting"]),
        ("import python_example.domain.greeting\n", ["python_example.domain.greeting"]),
        ("from python_example.api import app\n", ["python_example.api"]),
        ("import python_example\n", ["python_example"]),
        ("from python_example.domain import FakeClock\n", ["python_example.domain"]),
        ("from tests.support.fakes import FakeClock, build_clock\n", ["tests.support.fakes"]),
        ("import tests.support.fakes\n", ["tests.support.fakes"]),
        ("from conftest import client\n", ["conftest"]),
        ("from src.python_example.domain.greeting import greet\n", ["src.python_example.domain.greeting"]),
        ("from python_example.api.app import greet\n", ["python_example.api.app"]),
        ("from python_example.api.app import create_app, greet\n", ["python_example.api.app"]),
        ("from python_example.api.app import *\n", ["python_example.api.app"]),
        ("import python_example.api.app\n", ["python_example.api.app"]),
        ("import python_example.api.app as app\n", ["python_example.api.app"]),
        ("import importlib\n", ["importlib"]),
        ("from importlib import import_module\n", ["importlib"]),
        ("import runpy\n", ["runpy"]),
        ("greet = __import__('python_example.domain.greeting')\n", ["__import__"]),
        (
            "def steps() -> None:\n    from python_example.domain.greeting import greet\n",
            ["python_example.domain.greeting"],
        ),
    ],
    ids=[
        "domain function",
        "domain module",
        "entry point package instead of the entry point",
        "production package",
        "fake-named name from production code",
        "test helper next to a fake",
        "test support module",
        "root conftest",
        "service module through the src directory",
        "domain function re-exported by the entry point",
        "entry point factory next to a re-exported name",
        "every name of the entry point",
        "entry point module, reaching its imports by attribute",
        "aliased entry point module",
        "dynamic import module",
        "dynamic import function",
        "module runner",
        "dynamic import builtin",
        "import inside a step",
    ],
)
def test_rejects_acceptance_importing_past_the_public_edge(tmp_path: Path, source: str, modules: list[str]) -> None:
    violations = find_imports_past_the_public_edge(write_service(tmp_path, source))

    assert [violation.module for violation in violations] == modules


def test_reports_the_file_and_line_of_the_import(tmp_path: Path) -> None:
    source = "import pytest\n\nfrom python_example.domain.greeting import greet\n"

    assert find_imports_past_the_public_edge(write_service(tmp_path, source)) == [
        AcceptanceImport("acceptance/test_steps.py", 3, "python_example.domain.greeting"),
    ]


@pytest.mark.parametrize(
    "source",
    [
        "from python_example.api.app import create_app\n",
        "from python_example.api.app import create_app as build_app\n",
        "from tests.support.fakes import FakeClock, FakeRandom\n",
        "import json\nfrom pathlib import Path\n\nimport pytest\nfrom fastapi.testclient import TestClient\n",
        "from .steps import ask_for_greeting\n",
    ],
    ids=[
        "entry point factory",
        "aliased entry point factory",
        "fakes",
        "standard library and third parties",
        "acceptance module",
    ],
)
def test_accepts_acceptance_using_only_the_public_edge(tmp_path: Path, source: str) -> None:
    assert find_imports_past_the_public_edge(write_service(tmp_path, source)) == []


def test_service_acceptance_uses_only_the_public_edge() -> None:
    assert find_imports_past_the_public_edge(SERVICE_ROOT) == []
