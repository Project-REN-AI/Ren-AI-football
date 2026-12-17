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
DEFAULT_WORKERS = 2
DEFAULT_DATABASE_POOL_SIZE = 4


class InvalidConfigError(ValueError):
    """The configuration of the service breaks a rule, and the service must not start with it."""


@dataclass(frozen=True)
class IngestionConfig:
    """The commit of the StatsBomb Open Data the service reads, the Editions it ingests, how many workers ingest
    the Ingestion Batches in each replica and how many connections to Postgres each replica keeps at most."""

    open_data_commit: str
    editions: tuple[Edition, ...]
    workers: int = DEFAULT_WORKERS
    database_pool_size: int = DEFAULT_DATABASE_POOL_SIZE


def load_config() -> IngestionConfig:
    """Load the file named by ``INGESTION_CONFIG_FILE``, or the packaged default when it is unset or empty."""
    path = os.environ.get(CONFIG_FILE_VARIABLE)
    if path:
        return parse_config(Path(path).read_text())
    return parse_config(files("ingestion").joinpath("default_config.toml").read_text())


def parse_config(text: str) -> IngestionConfig:
    """Parse the TOML configuration; raise InvalidConfigError if ``open_data_commit`` is not a full lowercase commit
    SHA, if an Edition is malformed or listed twice, or unless ``workers`` is at least 1 and below
    ``database_pool_size``, each an integer, ``2`` and ``4`` when left out."""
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
    workers = _integer(document, "workers", DEFAULT_WORKERS)
    pool_size = _integer(document, "database_pool_size", DEFAULT_DATABASE_POOL_SIZE)
    if not 1 <= workers < pool_size:
        raise InvalidConfigError(
            f"workers must be at least 1 and below database_pool_size, got workers {workers}"
            f" and database_pool_size {pool_size}"
        )
    return IngestionConfig(commit, editions, workers, pool_size)


def _integer(document: dict[str, object], key: str, default: int) -> int:
    value = document.get(key, default)
    if not isinstance(value, int) or isinstance(value, bool):
        raise InvalidConfigError(f"{key} must be an integer, got {value!r}")
    return value


def _edition(entry: object) -> Edition:
    match entry:
        case {"competition": int(competition), "season": int(season)}:
            return Edition(competition, season)
    raise InvalidConfigError(f"an edition needs an integer competition and season, got {entry!r}")


def _edition_key(edition: Edition) -> tuple[int, int]:
    return edition.competition, edition.season
