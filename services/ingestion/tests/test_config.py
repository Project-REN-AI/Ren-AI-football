# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from pathlib import Path

import pytest

from ingestion.config import CONFIG_FILE_VARIABLE, IngestionConfig, InvalidConfigError, load_config, parse_config
from ingestion.domain.edition import Edition

COMMIT = "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb"
FOOTBALL_DATA_COMPETITIONS = {2, 7, 9, 11, 12, 16, 43, 55}
WORLD_CUP_2022 = "[[editions]]\ncompetition = 43\nseason = 106\n"
EURO_2024 = "[[editions]]\ncompetition = 55\nseason = 282\n"


def test_reads_the_commit_and_the_editions_in_order() -> None:
    config = parse_config(f'open_data_commit = "{COMMIT}"\n{WORLD_CUP_2022}{EURO_2024}')

    assert config == IngestionConfig(COMMIT, (Edition(43, 106), Edition(55, 282)))


@pytest.mark.parametrize(
    "commit_line",
    ["", 'open_data_commit = ""', 'open_data_commit = "4b73468"', f'open_data_commit = "{COMMIT.upper()}"'],
    ids=["missing", "empty", "abbreviated", "uppercase"],
)
def test_refuses_a_commit_that_is_not_a_full_sha(commit_line: str) -> None:
    with pytest.raises(InvalidConfigError, match="open_data_commit must be a 40-character lowercase commit SHA"):
        parse_config(f"{commit_line}\n{WORLD_CUP_2022}")


def test_refuses_an_edition_listed_twice() -> None:
    with pytest.raises(InvalidConfigError, match=r"editions lists more than once: competition 43 season 106$"):
        parse_config(f'open_data_commit = "{COMMIT}"\n{WORLD_CUP_2022}{EURO_2024}{WORLD_CUP_2022}')


@pytest.mark.parametrize(
    "edition",
    ["[[editions]]\ncompetition = 43\n", '[[editions]]\ncompetition = 43\nseason = "106"\n'],
    ids=["without season", "season as text"],
)
def test_refuses_a_malformed_edition(edition: str) -> None:
    with pytest.raises(InvalidConfigError, match="an edition needs an integer competition and season"):
        parse_config(f'open_data_commit = "{COMMIT}"\n{edition}')


def test_refuses_a_file_that_is_not_toml() -> None:
    with pytest.raises(InvalidConfigError, match="not valid TOML"):
        parse_config("open_data_commit =")


def test_the_default_reads_a_fixed_commit_and_only_competitions_football_data_covers(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.delenv(CONFIG_FILE_VARIABLE, raising=False)

    config = load_config()

    assert config.open_data_commit == COMMIT
    assert Edition(43, 106) in config.editions
    assert {edition.competition for edition in config.editions} == FOOTBALL_DATA_COMPETITIONS


def test_the_file_the_variable_names_replaces_the_default(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    path = tmp_path / "ingestion.toml"
    path.write_text(f'open_data_commit = "{"a" * 40}"\n{EURO_2024}')
    monkeypatch.setenv(CONFIG_FILE_VARIABLE, str(path))

    assert load_config() == IngestionConfig("a" * 40, (Edition(55, 282),))


def test_reads_the_workers_and_the_database_pool_size() -> None:
    config = parse_config(f'open_data_commit = "{COMMIT}"\nworkers = 3\ndatabase_pool_size = 5\n')

    assert (config.workers, config.database_pool_size) == (3, 5)


def test_two_workers_over_four_connections_when_left_out() -> None:
    config = parse_config(f'open_data_commit = "{COMMIT}"\n')

    assert (config.workers, config.database_pool_size) == (2, 4)


@pytest.mark.parametrize(
    ("lines", "workers", "pool_size"),
    [("workers = 0", 0, 4), ("workers = 4", 4, 4), ("workers = 3\ndatabase_pool_size = 2", 3, 2)],
    ids=["no worker", "as many workers as connections", "more workers than connections"],
)
def test_refuses_workers_not_below_the_database_pool_size(lines: str, workers: int, pool_size: int) -> None:
    with pytest.raises(
        InvalidConfigError,
        match=f"workers must be at least 1 and below database_pool_size, got workers {workers}"
        f" and database_pool_size {pool_size}$",
    ):
        parse_config(f'open_data_commit = "{COMMIT}"\n{lines}\n')


@pytest.mark.parametrize("line", ['workers = "2"', "database_pool_size = true"], ids=["workers", "pool size"])
def test_refuses_a_worker_count_or_pool_size_that_is_not_an_integer(line: str) -> None:
    with pytest.raises(InvalidConfigError, match="must be an integer"):
        parse_config(f'open_data_commit = "{COMMIT}"\n{line}\n')
