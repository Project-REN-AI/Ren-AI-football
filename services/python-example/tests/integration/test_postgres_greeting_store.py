# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator
from itertools import count

import psycopg
import pytest
from psycopg.conninfo import make_conninfo
from support.compose import compose_image
from support.greeting_store_contract import GreetingStoreContract
from testcontainers.community.postgres import PostgresContainer

from python_example.domain.greeting_store import GreetingStore
from python_example.persistence.postgres_greeting_store import PostgresGreetingStore

DATABASE_NAMES = (f"greeting_store_{n}" for n in count())


@pytest.fixture(scope="module")
def postgres() -> Iterator[PostgresContainer]:
    with PostgresContainer(compose_image("postgres"), driver=None) as container:
        yield container


class TestPostgresGreetingStore(GreetingStoreContract):
    @pytest.fixture
    def greeting_store(self, postgres: PostgresContainer) -> GreetingStore:
        database = next(DATABASE_NAMES)
        with psycopg.connect(postgres.get_connection_url(), autocommit=True) as connection:
            connection.execute(f"CREATE DATABASE {database}")
        return PostgresGreetingStore(make_conninfo(postgres.get_connection_url(), dbname=database))
