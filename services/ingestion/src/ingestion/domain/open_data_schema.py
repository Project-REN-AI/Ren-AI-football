# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
from collections.abc import Mapping
from dataclasses import dataclass
from typing import Any

from jsonschema import Draft202012Validator
from jsonschema.exceptions import SchemaError, ValidationError

from ingestion.domain.open_data_source import OpenDataFileKind

MAX_ERROR_LENGTH = 300
_ELLIPSIS = "…"


@dataclass(frozen=True)
class SchemaValidation:
    """The verdict of the schema of its kind on the content of an Open Data file: passed without ``error``, or
    failed with the first error, in document order."""

    error: str | None = None

    @property
    def passed(self) -> bool:
        return self.error is None


PASSED = SchemaValidation()


class OpenDataSchemas:
    """The JSON Schema of each kind of Open Data file, as ``contracts/statsbomb-open-data`` keeps them.

    Raise ValueError if ``schemas`` misses a kind or a schema is not a valid JSON Schema."""

    def __init__(self, schemas: Mapping[OpenDataFileKind, Mapping[str, Any]]) -> None:
        missing = sorted(kind.value for kind in OpenDataFileKind if kind not in schemas)
        if missing:
            raise ValueError(f"no JSON Schema for the Open Data files of kind {', '.join(missing)}")
        for kind, schema in schemas.items():
            try:
                Draft202012Validator.check_schema(schema)
            except SchemaError as error:
                raise ValueError(f"the JSON Schema of the {kind} files is not valid: {error.message}") from error
        self._validators = {kind: Draft202012Validator(schema) for kind, schema in schemas.items()}

    def validate(self, kind: OpenDataFileKind, content: bytes) -> SchemaValidation:
        """Validate ``content`` against the schema of ``kind``. Content that is not JSON as RFC 8259 defines it, in
        UTF-8 without ``NaN`` nor ``Infinity``, or that nests too deep to read, fails at the root."""
        try:
            document = json.loads(content.decode("utf-8"), parse_constant=_refuse_constant)
            errors = sorted(self._validators[kind].iter_errors(document), key=_document_order)
        except (ValueError, RecursionError) as error:
            return SchemaValidation(_bounded(f"/: the file is not JSON: {error}"))
        if not errors:
            return PASSED
        first = errors[0]
        return SchemaValidation(_bounded(f"{_pointer(first)}: {first.message}"))


def _refuse_constant(constant: str) -> object:
    raise ValueError(f"{constant} is not a JSON number")


def _document_order(error: ValidationError) -> tuple[tuple[bool, int | str], ...]:
    return tuple((isinstance(part, str), part) for part in error.absolute_path)


def _pointer(error: ValidationError) -> str:
    parts = [str(part).replace("~", "~0").replace("/", "~1") for part in error.absolute_path]
    return "/" + "/".join(parts)


def _bounded(error: str) -> str:
    if len(error) <= MAX_ERROR_LENGTH:
        return error
    return error[: MAX_ERROR_LENGTH - len(_ELLIPSIS)] + _ELLIPSIS
