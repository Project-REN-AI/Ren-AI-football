# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import os
import re
import tomllib
from dataclasses import dataclass
from importlib.resources import files
from pathlib import Path

from ingestion.domain.edition import Edition

CONFIG_FILE_VARIABLE = "INGESTION_CONFIG_FILE"
_COMMIT_SHA = re.compile(r"[0-9a-f]{40}")


class InvalidConfigError(ValueError):
    """The configuration of the service breaks a rule, and the service must not start with it."""


@dataclass(frozen=True)
class IngestionConfig:
    """The commit of the StatsBomb Open Data the service reads, and the Editions it ingests."""

    open_data_commit: str
    editions: tuple[Edition, ...]


def load_config() -> IngestionConfig:
    """Load the file named by ``INGESTION_CONFIG_FILE``, or the packaged default when it is unset or empty."""
    path = os.environ.get(CONFIG_FILE_VARIABLE)
    if path:
        return parse_config(Path(path).read_text())
    return parse_config(files("ingestion").joinpath("default_config.toml").read_text())


def parse_config(text: str) -> IngestionConfig:
    """Parse the TOML configuration; raise InvalidConfigError if ``open_data_commit`` is not a full lowercase commit
    SHA, or if an Edition is malformed or listed twice."""
    try:
        document = tomllib.loads(text)
    except tomllib.TOMLDecodeError as error:
        raise InvalidConfigError(f"the configuration is not valid TOML: {error}") from error
    commit = document.get("open_data_commit")
    if not isinstance(commit, str) or not _COMMIT_SHA.fullmatch(commit):
        raise InvalidConfigError(f"open_data_commit must be a 40-character lowercase commit SHA, got {commit!r}")
    editions = tuple(_edition(entry) for entry in document.get("editions", []))
    repeated = sorted({edition for edition in editions if editions.count(edition) > 1}, key=_edition_key)
    if repeated:
        listed = ", ".join(f"competition {e.competition} season {e.season}" for e in repeated)
        raise InvalidConfigError(f"editions lists more than once: {listed}")
    return IngestionConfig(commit, editions)


def _edition(entry: object) -> Edition:
    match entry:
        case {"competition": int(competition), "season": int(season)}:
            return Edition(competition, season)
    raise InvalidConfigError(f"an edition needs an integer competition and season, got {entry!r}")


def _edition_key(edition: Edition) -> tuple[int, int]:
    return edition.competition, edition.season
