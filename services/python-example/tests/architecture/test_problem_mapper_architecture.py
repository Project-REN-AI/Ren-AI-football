# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import ast
import re
from dataclasses import dataclass
from http import HTTPStatus
from pathlib import Path

import python_example

PACKAGE_ROOT = Path(python_example.__file__).parent
MAPPER_MODULE = "api/problem.py"
WEB_FRAMEWORKS = frozenset({"fastapi", "starlette"})
HTTP_EXCEPTION = "HTTPException"
RESPONSE_CLASS_SUFFIX = "Response"
STATUS_CODE = "status_code"
FIRST_ERROR_STATUS = 400
STATUS_CONSTANT = re.compile(r"HTTP_(\d{3})_\w+")


@dataclass(frozen=True)
class ErrorResponseOutsideMapper:
    file: str
    line: int
    construct: str


def find_error_responses_outside_mapper(package_root: Path) -> list[ErrorResponseOutsideMapper]:
    modules = {
        path.relative_to(package_root).with_suffix("").as_posix().replace("/", "."): ast.parse(path.read_text())
        for path in sorted(package_root.rglob("*.py"))
    }
    response_classes = _response_classes(package_root.name, modules)
    return [
        violation
        for name, module in modules.items()
        if f"{name.replace('.', '/')}.py" != MAPPER_MODULE
        for violation in _error_responses(f"{name.replace('.', '/')}.py", module, response_classes[name])
    ]


def _response_classes(package: str, modules: dict[str, ast.Module]) -> dict[str, dict[str, str]]:
    response_classes: dict[str, dict[str, str]] = {name: {} for name in modules}
    changed = True
    while changed:
        changed = False
        for name, module in modules.items():
            local = response_classes[name]
            framework_imports = _framework_imports(module)
            for node in ast.walk(module):
                found: dict[str, str] = {}
                if isinstance(node, ast.ImportFrom) and _is_web_framework(node.module):
                    found = {
                        alias.asname or alias.name: alias.name
                        for alias in node.names
                        if alias.name.endswith(RESPONSE_CLASS_SUFFIX)
                    }
                elif isinstance(node, ast.ImportFrom) and (source := _package_module(package, name, node)) in modules:
                    found = {
                        alias.asname or alias.name: response_classes[source][alias.name]
                        for alias in node.names
                        if alias.name in response_classes[source]
                    }
                elif isinstance(node, ast.ClassDef) and any(
                    _response_class(base, framework_imports, local) for base in node.bases
                ):
                    found = {node.name: node.name}
                if new := {key: value for key, value in found.items() if key not in local}:
                    local |= new
                    changed = True
    return response_classes


def _package_module(package: str, importer: str, node: ast.ImportFrom) -> str | None:
    if node.level == 0:
        prefix = f"{package}."
        return node.module.removeprefix(prefix) if node.module and node.module.startswith(prefix) else None
    importer_package = importer.split(".")[: -node.level]
    return ".".join([*importer_package, *([node.module] if node.module else [])])


def _error_responses(
    file: str, module: ast.Module, response_classes: dict[str, str]
) -> list[ErrorResponseOutsideMapper]:
    framework_imports = _framework_imports(module)
    found = []
    for node in ast.walk(module):
        if isinstance(node, ast.ImportFrom) and _is_web_framework(node.module):
            found += [
                ErrorResponseOutsideMapper(file, node.lineno, a.name) for a in node.names if a.name == HTTP_EXCEPTION
            ]
        elif isinstance(node, ast.Attribute) and node.attr == HTTP_EXCEPTION and _root_name(node) in framework_imports:
            found.append(ErrorResponseOutsideMapper(file, node.lineno, HTTP_EXCEPTION))
        elif isinstance(node, ast.Call) and (
            response_class := _response_class(node.func, framework_imports, response_classes)
        ):
            if not _has_success_status(node):
                found.append(ErrorResponseOutsideMapper(file, node.lineno, response_class))
        elif isinstance(node, ast.Assign | ast.AugAssign | ast.AnnAssign):
            targets = node.targets if isinstance(node, ast.Assign) else [node.target]
            if any(isinstance(t, ast.Attribute) and t.attr == STATUS_CODE for t in targets) and not (
                isinstance(node, ast.Assign | ast.AnnAssign) and node.value and _is_success_status(node.value)
            ):
                found.append(ErrorResponseOutsideMapper(file, node.lineno, STATUS_CODE))
    return found


def _framework_imports(module: ast.Module) -> dict[str, str]:
    imported: dict[str, str] = {}
    for node in ast.walk(module):
        if isinstance(node, ast.Import):
            imported |= {
                alias.asname or alias.name.split(".")[0]: alias.name
                for alias in node.names
                if _is_web_framework(alias.name)
            }
        elif isinstance(node, ast.ImportFrom) and _is_web_framework(node.module):
            imported |= {alias.asname or alias.name: alias.name for alias in node.names}
    return imported


def _is_web_framework(module: str | None) -> bool:
    return module is not None and module.split(".")[0] in WEB_FRAMEWORKS


def _root_name(expression: ast.expr) -> str | None:
    while isinstance(expression, ast.Attribute):
        expression = expression.value
    return expression.id if isinstance(expression, ast.Name) else None


def _response_class(
    expression: ast.expr, framework_imports: dict[str, str], response_classes: dict[str, str]
) -> str | None:
    if isinstance(expression, ast.Name):
        return response_classes.get(expression.id)
    if (
        isinstance(expression, ast.Attribute)
        and _root_name(expression) in framework_imports
        and expression.attr.endswith(RESPONSE_CLASS_SUFFIX)
    ):
        return expression.attr
    return None


def _has_success_status(call: ast.Call) -> bool:
    if any(isinstance(argument, ast.Starred) for argument in call.args[:2]):
        return False
    status_codes = [keyword.value for keyword in call.keywords if keyword.arg == STATUS_CODE] + call.args[1:2]
    if not status_codes:
        return all(keyword.arg is not None for keyword in call.keywords)
    return _is_success_status(status_codes[0])


def _is_success_status(expression: ast.expr) -> bool:
    status_code = _literal_status(expression)
    return status_code is not None and status_code < FIRST_ERROR_STATUS


def _literal_status(expression: ast.expr) -> int | None:
    if isinstance(expression, ast.Constant) and type(expression.value) is int:
        return expression.value
    if isinstance(expression, ast.Attribute) and _root_name(expression) == "HTTPStatus":
        return HTTPStatus[expression.attr].value if expression.attr in HTTPStatus.__members__ else None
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


def test_rejects_any_framework_response_with_an_error_status(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {
            "api/app.py": (
                "from fastapi import Response\n"
                "from fastapi.responses import ORJSONResponse, PlainTextResponse\n"
                "import fastapi.responses as responses\n"
                "\n"
                "Response(status_code=503)\n"
                "PlainTextResponse('gone', 410)\n"
                "ORJSONResponse(*arguments)\n"
                "responses.HTMLResponse('', status_code=500)\n"
            ),
        },
    )

    assert find_error_responses_outside_mapper(package) == [
        ErrorResponseOutsideMapper("api/app.py", 5, "Response"),
        ErrorResponseOutsideMapper("api/app.py", 6, "PlainTextResponse"),
        ErrorResponseOutsideMapper("api/app.py", 7, "ORJSONResponse"),
        ErrorResponseOutsideMapper("api/app.py", 8, "HTMLResponse"),
    ]


def test_rejects_an_error_status_set_on_a_response_after_it_is_built(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {
            "api/app.py": (
                "from fastapi import Response\n"
                "\n"
                "def read(response: Response) -> None:\n"
                "    response.status_code = 404\n"
                "    response.status_code = 204\n"
            ),
        },
    )

    assert find_error_responses_outside_mapper(package) == [
        ErrorResponseOutsideMapper("api/app.py", 4, "status_code"),
    ]


def test_accepts_success_responses_and_names_that_are_not_from_the_framework(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {
            "api/app.py": (
                "import http.client\n"
                "from http import HTTPStatus\n"
                "from fastapi import Response\n"
                "\n"
                "Response(status_code=HTTPStatus.NO_CONTENT)\n"
                "GreetingResponse(message='hi', status_code=404)\n"
                "try:\n"
                "    pass\n"
                "except http.client.HTTPException:\n"
                "    pass\n"
            ),
        },
    )

    assert find_error_responses_outside_mapper(package) == []


def test_rejects_a_response_subclass_with_an_error_status(tmp_path: Path) -> None:
    package = write_package(
        tmp_path,
        {
            "api/app.py": (
                "from fastapi.responses import JSONResponse\n"
                "\n"
                "class ProblemResponse(JSONResponse):\n"
                "    media_type = 'application/problem+json'\n"
                "\n"
                "ProblemResponse({}, status_code=404)\n"
                "ProblemResponse({})\n"
            ),
        },
    )

    assert find_error_responses_outside_mapper(package) == [
        ErrorResponseOutsideMapper("api/app.py", 6, "ProblemResponse"),
    ]


def test_rejects_response_classes_reached_through_another_module_of_the_package(tmp_path: Path) -> None:
    package = write_package(
        tmp_path / "python_example",
        {
            "api/responses.py": (
                "from fastapi import responses\n"
                "from fastapi.responses import JSONResponse as Json\n"
                "\n"
                "class BaseResponse(responses.JSONResponse):\n"
                "    pass\n"
                "\n"
                "class ProblemResponse(BaseResponse):\n"
                "    pass\n"
            ),
            "api/app.py": (
                "from python_example.api.responses import ProblemResponse\n"
                "from .responses import Json\n"
                "\n"
                "ProblemResponse({}, status_code=404)\n"
                "Json({}, 500)\n"
            ),
        },
    )

    assert find_error_responses_outside_mapper(package) == [
        ErrorResponseOutsideMapper("api/app.py", 4, "ProblemResponse"),
        ErrorResponseOutsideMapper("api/app.py", 5, "JSONResponse"),
    ]


def test_rejects_a_name_bound_to_alternative_response_classes(tmp_path: Path) -> None:
    package = write_package(
        tmp_path / "python_example",
        {
            "api/app.py": (
                "try:\n"
                "    from fastapi.responses import ORJSONResponse as Json\n"
                "except ImportError:\n"
                "    from fastapi.responses import JSONResponse as Json\n"
                "\n"
                "Json({}, status_code=404)\n"
            ),
        },
    )

    assert [(violation.file, violation.line) for violation in find_error_responses_outside_mapper(package)] == [
        ("api/app.py", 6),
    ]
