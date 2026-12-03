# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import ast
import re
from dataclasses import dataclass
from pathlib import Path

import python_example

PACKAGE_ROOT = Path(python_example.__file__).parent
MAPPER_MODULE = "api/problem.py"
WEB_FRAMEWORKS = frozenset({"fastapi", "starlette"})
HTTP_EXCEPTION = "HTTPException"
JSON_RESPONSE = "JSONResponse"
FIRST_ERROR_STATUS = 400
STATUS_CONSTANT = re.compile(r"HTTP_(\d{3})_\w+")


@dataclass(frozen=True)
class ErrorResponseOutsideMapper:
    file: str
    line: int
    construct: str


def find_error_responses_outside_mapper(package_root: Path) -> list[ErrorResponseOutsideMapper]:
    violations = []
    for path in sorted(package_root.rglob("*.py")):
        relative_path = path.relative_to(package_root).as_posix()
        if relative_path != MAPPER_MODULE:
            violations += [
                ErrorResponseOutsideMapper(relative_path, line, construct)
                for line, construct in _error_responses(ast.parse(path.read_text()))
            ]
    return violations


def _error_responses(module: ast.Module) -> list[tuple[int, str]]:
    json_response_names = {
        alias.asname or alias.name
        for node in ast.walk(module)
        if isinstance(node, ast.ImportFrom) and _is_web_framework(node.module)
        for alias in node.names
        if alias.name == JSON_RESPONSE
    }
    found = []
    for node in ast.walk(module):
        if isinstance(node, ast.ImportFrom) and _is_web_framework(node.module):
            found += [(node.lineno, HTTP_EXCEPTION) for alias in node.names if alias.name == HTTP_EXCEPTION]
        elif isinstance(node, ast.Attribute) and node.attr == HTTP_EXCEPTION:
            found.append((node.lineno, HTTP_EXCEPTION))
        elif (
            isinstance(node, ast.Call)
            and _called_name(node.func) in {JSON_RESPONSE, *json_response_names}
            and not _has_success_status(node)
        ):
            found.append((node.lineno, JSON_RESPONSE))
    return found


def _is_web_framework(module: str | None) -> bool:
    return module is not None and module.split(".")[0] in WEB_FRAMEWORKS


def _called_name(function: ast.expr) -> str | None:
    if isinstance(function, ast.Name):
        return function.id
    if isinstance(function, ast.Attribute) and function.attr == JSON_RESPONSE:
        return function.attr
    return None


def _has_success_status(call: ast.Call) -> bool:
    status_codes = [keyword.value for keyword in call.keywords if keyword.arg == "status_code"] + call.args[1:2]
    if not status_codes:
        return all(keyword.arg is not None for keyword in call.keywords)
    status_code = _literal_status(status_codes[0])
    return status_code is not None and status_code < FIRST_ERROR_STATUS


def _literal_status(expression: ast.expr) -> int | None:
    if isinstance(expression, ast.Constant) and type(expression.value) is int:
        return expression.value
    if isinstance(expression, ast.Attribute | ast.Name):
        named_status = STATUS_CONSTANT.fullmatch(
            expression.attr if isinstance(expression, ast.Attribute) else expression.id
        )
        return int(named_status.group(1)) if named_status else None
    return None


def write_package(root: Path, files: dict[str, str]) -> Path:
    for relative_path, source in files.items():
        path = root / relative_path
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
    return root


def test_rejects_http_exception_outside_the_mapper(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {"api/app.py": "from fastapi import HTTPException\n\nraise HTTPException(status_code=404)\n"},
    )

    assert find_error_responses_outside_mapper(package) == [
        ErrorResponseOutsideMapper("api/app.py", 1, "HTTPException"),
    ]


def test_rejects_http_exception_reached_through_its_module(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {"api/app.py": "import starlette.exceptions\n\nraise starlette.exceptions.HTTPException(404)\n"},
    )

    assert find_error_responses_outside_mapper(package) == [
        ErrorResponseOutsideMapper("api/app.py", 3, "HTTPException"),
    ]


def test_rejects_json_response_with_an_error_status_outside_the_mapper(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {
            "api/app.py": (
                "from fastapi import status\n"
                "from fastapi.responses import JSONResponse as Json\n"
                "import starlette.responses\n"
                "\n"
                "Json({}, status_code=422)\n"
                "Json({}, 404)\n"
                "Json({}, status_code=status.HTTP_503_SERVICE_UNAVAILABLE)\n"
                "starlette.responses.JSONResponse({}, status_code=400)\n"
            ),
        },
    )

    assert find_error_responses_outside_mapper(package) == [
        ErrorResponseOutsideMapper("api/app.py", 5, "JSONResponse"),
        ErrorResponseOutsideMapper("api/app.py", 6, "JSONResponse"),
        ErrorResponseOutsideMapper("api/app.py", 7, "JSONResponse"),
        ErrorResponseOutsideMapper("api/app.py", 8, "JSONResponse"),
    ]


def test_rejects_json_response_whose_status_is_not_known_to_be_a_success(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {
            "api/app.py": (
                "from fastapi.responses import JSONResponse\n"
                "\n"
                "def respond(status_code: int, **options: object) -> JSONResponse:\n"
                "    JSONResponse({}, **options)\n"
                "    return JSONResponse({}, status_code=status_code)\n"
            ),
        },
    )

    assert find_error_responses_outside_mapper(package) == [
        ErrorResponseOutsideMapper("api/app.py", 4, "JSONResponse"),
        ErrorResponseOutsideMapper("api/app.py", 5, "JSONResponse"),
    ]


def test_accepts_json_response_with_a_success_status(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {
            "api/app.py": (
                "from fastapi import status\n"
                "from fastapi.responses import JSONResponse\n"
                "\n"
                "JSONResponse({})\n"
                "JSONResponse({}, status_code=201)\n"
                "JSONResponse({}, status.HTTP_202_ACCEPTED)\n"
            ),
        },
    )

    assert find_error_responses_outside_mapper(package) == []


def test_accepts_error_responses_inside_the_mapper(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {
            "api/problem.py": (
                "from fastapi.responses import JSONResponse\n"
                "from starlette.exceptions import HTTPException\n"
                "\n"
                "JSONResponse({}, status_code=404)\n"
            ),
        },
    )

    assert find_error_responses_outside_mapper(package) == []


def test_service_builds_error_responses_only_in_the_mapper() -> None:
    assert find_error_responses_outside_mapper(PACKAGE_ROOT) == []
