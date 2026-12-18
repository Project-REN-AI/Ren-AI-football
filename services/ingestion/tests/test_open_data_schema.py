# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import copy
import json
from collections.abc import Callable
from typing import Any

import pytest
from support.ingestion_batches import WORLD_CUP_2022
from support.open_data_samples import SCHEMAS, competitions, encoded, events, lineups, matches, three_sixty

from ingestion.domain.open_data_schema import MAX_ERROR_LENGTH, PASSED, OpenDataSchemas, SchemaValidation
from ingestion.domain.open_data_source import OpenDataFileKind

MATCH = 3857256

Document = list[dict[str, object]]

VALID = {
    OpenDataFileKind.COMPETITIONS: lambda: competitions([WORLD_CUP_2022]),
    OpenDataFileKind.MATCHES: lambda: matches(WORLD_CUP_2022, [MATCH]),
    OpenDataFileKind.EVENTS: lambda: events(MATCH),
    OpenDataFileKind.LINEUPS: lambda: lineups(MATCH),
    OpenDataFileKind.THREE_SIXTY: lambda: three_sixty(MATCH),
}


def _without(field: str) -> Callable[[Document], None]:
    def change(document: Document) -> None:
        del document[0][field]

    return change


def _set(path: tuple[str | int, ...], value: object) -> Callable[[Document], None]:
    def change(document: Document) -> None:
        target: Any = document[0]
        for part in path[:-1]:
            target = target[part]
        target[path[-1]] = value

    return change


@pytest.mark.parametrize("kind", list(OpenDataFileKind), ids=[kind.value for kind in OpenDataFileKind])
def test_a_file_in_the_shape_of_its_schema_passes(kind: OpenDataFileKind) -> None:
    assert SCHEMAS.validate(kind, encoded(VALID[kind]())) == PASSED


@pytest.mark.parametrize("kind", list(OpenDataFileKind), ids=[kind.value for kind in OpenDataFileKind])
def test_an_empty_list_passes(kind: OpenDataFileKind) -> None:
    assert SCHEMAS.validate(kind, b"[]") == PASSED


@pytest.mark.parametrize(
    ("kind", "change", "error"),
    [
        (OpenDataFileKind.COMPETITIONS, _without("season_id"), "/0: 'season_id' is a required property"),
        (
            OpenDataFileKind.COMPETITIONS,
            _set(("competition_youth",), "no"),
            "/0/competition_youth: 'no' is not of type 'boolean'",
        ),
        (OpenDataFileKind.MATCHES, _without("match_id"), "/0: 'match_id' is a required property"),
        (
            OpenDataFileKind.MATCHES,
            _set(("home_team", "home_team_id"), "1"),
            "/0/home_team/home_team_id: '1' is not of type 'integer'",
        ),
        (
            OpenDataFileKind.MATCHES,
            _set(("match_date",), "11/06/2026"),
            "/0/match_date: '11/06/2026' does not match '^\\\\d{4}-\\\\d{2}-\\\\d{2}$'",
        ),
        (OpenDataFileKind.EVENTS, _without("type"), "/0: 'type' is a required property"),
        (OpenDataFileKind.EVENTS, _set(("period",), 6), "/0/period: 6 is greater than the maximum of 5"),
        (OpenDataFileKind.EVENTS, _set(("location",), [60.0]), "/0/location: [60.0] is too short"),
        (OpenDataFileKind.LINEUPS, _without("lineup"), "/0: 'lineup' is a required property"),
        (
            OpenDataFileKind.LINEUPS,
            _set(("lineup", 0, "player_id"), None),
            "/0/lineup/0/player_id: None is not of type 'integer'",
        ),
        (OpenDataFileKind.THREE_SIXTY, _without("event_uuid"), "/0: 'event_uuid' is a required property"),
        (
            OpenDataFileKind.THREE_SIXTY,
            _set(("freeze_frame", 0, "teammate"), 1),
            "/0/freeze_frame/0/teammate: 1 is not of type 'boolean'",
        ),
    ],
    ids=[
        "competitions without season",
        "competitions with a youth flag as text",
        "matches without match id",
        "matches with a team id as text",
        "matches with a date out of ISO 8601",
        "events without type",
        "events in a sixth period",
        "events with a location of one coordinate",
        "lineups without lineup",
        "lineups with a player without id",
        "three-sixty without event",
        "three-sixty with a teammate flag as a number",
    ],
)
def test_a_file_outside_its_schema_fails_with_the_json_pointer_and_the_reason(
    kind: OpenDataFileKind, change: Callable[[Document], None], error: str
) -> None:
    document = copy.deepcopy(VALID[kind]())
    change(document)

    assert SCHEMAS.validate(kind, encoded(document)) == SchemaValidation(error)


@pytest.mark.parametrize("kind", list(OpenDataFileKind), ids=[kind.value for kind in OpenDataFileKind])
def test_a_file_that_is_not_a_list_fails_at_the_root(kind: OpenDataFileKind) -> None:
    assert SCHEMAS.validate(kind, b'{"match_id": 1}') == SchemaValidation("/: {'match_id': 1} is not of type 'array'")


NOT_JSON = {
    "empty": b"",
    "truncated": b"[{",
    "not UTF-8": b"\xff\xfe",
    "UTF-16": json.dumps(events(MATCH)).encode("utf-16"),
    "UTF-32": json.dumps(events(MATCH)).encode("utf-32"),
    "UTF-8 with a byte order mark": b"\xef\xbb\xbf" + encoded(events(MATCH)),
    "NaN": encoded(events(MATCH)).replace(b'"duration": 1.2', b'"duration": NaN'),
    "Infinity": encoded(events(MATCH)).replace(b'"duration": 1.2', b'"duration": -Infinity'),
    "nested past the recursion limit": b"[" * 100_000 + b"]" * 100_000,
}


@pytest.mark.parametrize("content", list(NOT_JSON.values()), ids=list(NOT_JSON))
def test_a_file_that_is_not_json_fails_at_the_root(content: bytes) -> None:
    validation = SCHEMAS.validate(OpenDataFileKind.EVENTS, content)

    assert not validation.passed
    assert validation.error is not None
    assert validation.error.startswith("/: the file is not JSON: ")


def test_the_first_error_is_the_earliest_in_the_document() -> None:
    document = events(MATCH) * 3
    document[2] = {**document[2], "index": 0}
    document[1] = {**document[1], "minute": -1}

    assert SCHEMAS.validate(OpenDataFileKind.EVENTS, encoded(document)) == SchemaValidation(
        "/1/minute: -1 is less than the minimum of 0"
    )


def test_a_field_name_with_a_slash_is_escaped_in_the_pointer() -> None:
    schemas = OpenDataSchemas(
        {
            **{kind: {} for kind in OpenDataFileKind},
            OpenDataFileKind.EVENTS: {"properties": {"a/b~c": {"type": "integer"}}},
        }
    )

    assert schemas.validate(OpenDataFileKind.EVENTS, b'{"a/b~c": "x"}') == SchemaValidation(
        "/a~1b~0c: 'x' is not of type 'integer'"
    )


def test_a_long_error_is_cut_to_its_bound() -> None:
    validation = SCHEMAS.validate(OpenDataFileKind.EVENTS, encoded({"id": "x" * 1000}))

    assert validation.error is not None
    assert len(validation.error) == MAX_ERROR_LENGTH
    assert validation.error.startswith("/: {'id': 'xxx")
    assert validation.error.endswith("…")


def test_refuses_schemas_that_miss_a_kind() -> None:
    with pytest.raises(ValueError, match="no JSON Schema for the Open Data files of kind lineups, three-sixty"):
        OpenDataSchemas({kind: {} for kind in OpenDataFileKind if kind.value not in {"lineups", "three-sixty"}})


def test_refuses_a_schema_that_is_not_a_json_schema() -> None:
    with pytest.raises(ValueError, match="is not valid under any of the given schemas"):
        OpenDataSchemas({kind: {"type": "list"} for kind in OpenDataFileKind})
