# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import psycopg

CREATE_TABLE = (
    "CREATE TABLE IF NOT EXISTS greetings (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, message text NOT NULL)"
)


class PostgresGreetingStore:
    """GreetingStore over the Postgres database at ``conninfo``; creates its ``greetings`` table if missing."""

    def __init__(self, conninfo: str) -> None:
        self._conninfo = conninfo
        with psycopg.connect(self._conninfo) as connection:
            connection.execute(CREATE_TABLE)

    def save(self, message: str) -> None:
        with psycopg.connect(self._conninfo) as connection:
            connection.execute("INSERT INTO greetings (message) VALUES (%s)", (message,))

    def messages(self) -> list[str]:
        with psycopg.connect(self._conninfo) as connection:
            rows = connection.execute("SELECT message FROM greetings ORDER BY id").fetchall()
        return [message for (message,) in rows]
