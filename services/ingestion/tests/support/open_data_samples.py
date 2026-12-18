# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
from collections.abc import Sequence
from uuid import NAMESPACE_URL, uuid5

from ingestion.config import load_open_data_schemas
from ingestion.domain.edition import Edition
from ingestion.domain.open_data_source import OpenDataFileKind

SCHEMAS = load_open_data_schemas()

BROKEN_EVENTS = b'[{"id": "not an event"}]'
BROKEN_EVENTS_ERROR = "/0: 'index' is a required property"


def _named(identifier: int, name: str) -> dict[str, object]:
    return {"id": identifier, "name": name}


def competitions(editions: Sequence[Edition]) -> list[dict[str, object]]:
    """A competitions file, in the shape of its schema, listing ``editions``."""
    return [
        {
            "competition_id": edition.competition,
            "season_id": edition.season,
            "country_name": "International",
            "competition_name": f"Competition {edition.competition}",
            "competition_gender": "male",
            "competition_youth": False,
            "competition_international": True,
            "season_name": f"Season {edition.season}",
            "match_updated": "2026-01-01T00:00:00.000000",
            "match_updated_360": None,
            "match_available": "2026-01-01T00:00:00.000000",
            "match_available_360": None,
        }
        for edition in editions
    ]


def matches(edition: Edition, match_ids: Sequence[int]) -> list[dict[str, object]]:
    """A matches file of ``edition``, in the shape of its schema, listing ``match_ids``."""
    return [
        {
            "match_id": match,
            "match_date": "2026-06-11",
            "kick_off": "21:00:00.000",
            "competition": {
                "competition_id": edition.competition,
                "competition_name": f"Competition {edition.competition}",
                "country_name": "International",
            },
            "season": {"season_id": edition.season, "season_name": f"Season {edition.season}"},
            "home_team": {
                "home_team_id": 1,
                "home_team_name": "Home",
                "home_team_gender": "male",
                "home_team_group": None,
                "country": _named(1, "Home Country"),
                "managers": [],
            },
            "away_team": {
                "away_team_id": 2,
                "away_team_name": "Away",
                "away_team_gender": "male",
                "away_team_group": None,
                "country": _named(2, "Away Country"),
                "managers": [],
            },
            "home_score": 1,
            "away_score": 0,
            "match_status": "available",
            "match_status_360": "unscheduled",
            "last_updated": "2026-01-01T00:00:00.000000",
            "last_updated_360": None,
            "metadata": {"data_version": "1.1.0"},
            "match_week": 1,
            "competition_stage": _named(1, "Group Stage"),
        }
        for match in match_ids
    ]


def _event_id(match: int) -> str:
    return str(uuid5(NAMESPACE_URL, f"ren-football:sample-event:{match}"))


def events(match: int) -> list[dict[str, object]]:
    """An events file of ``match``, in the shape of its schema: its kick-off pass."""
    home = _named(1, "Home")
    return [
        {
            "id": _event_id(match),
            "index": 1,
            "period": 1,
            "timestamp": "00:00:00.000",
            "minute": 0,
            "second": 0,
            "type": _named(30, "Pass"),
            "possession": 1,
            "possession_team": home,
            "play_pattern": _named(9, "From Kick Off"),
            "team": home,
            "player": _named(10, "Home Player"),
            "position": _named(23, "Center Forward"),
            "location": [60.0, 40.0],
            "duration": 1.2,
            "related_events": [],
            "pass": {"length": 10.5},
        }
    ]


def lineups(match: int) -> list[dict[str, object]]:
    """A lineups file of ``match``, in the shape of its schema: one player for each team."""
    return [
        {
            "team_id": team,
            "team_name": name,
            "lineup": [
                {
                    "player_id": match * 10 + team,
                    "player_name": f"{name} Player",
                    "player_nickname": None,
                    "jersey_number": 9,
                    "country": _named(team, f"{name} Country"),
                    "cards": [],
                    "positions": [
                        {
                            "position_id": 23,
                            "position": "Center Forward",
                            "from": "00:00",
                            "to": None,
                            "from_period": 1,
                            "to_period": None,
                            "start_reason": "Starting XI",
                            "end_reason": "Final Whistle",
                        }
                    ],
                }
            ],
        }
        for team, name in ((1, "Home"), (2, "Away"))
    ]


def three_sixty(match: int) -> list[dict[str, object]]:
    """A 360 file of ``match``, in the shape of its schema: the frame of its kick-off pass."""
    return [
        {
            "event_uuid": _event_id(match),
            "visible_area": [0.0, 0.0, 120.0, 0.0, 120.0, 80.0, 0.0, 80.0, 0.0, 0.0],
            "freeze_frame": [{"teammate": True, "actor": True, "keeper": False, "location": [60.0, 40.0]}],
        }
    ]


MATCH_FILES = {
    OpenDataFileKind.EVENTS: events,
    OpenDataFileKind.LINEUPS: lineups,
    OpenDataFileKind.THREE_SIXTY: three_sixty,
}


def encoded(document: object) -> bytes:
    return json.dumps(document).encode()
