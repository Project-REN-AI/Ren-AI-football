# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import asyncio

from starlette.types import Message, Receive, Scope, Send

from ingestion.api.ports import PortDispatcher


class RecordingApp:
    """ASGI application that records the type and the local port of each scope it receives."""

    def __init__(self) -> None:
        self.received: list[tuple[str, int | None]] = []

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        server = scope.get("server")
        self.received.append((scope["type"], None if server is None else server[1]))


async def nothing() -> Message:
    return {}


async def discard(_: Message) -> None:
    return None


def test_hands_each_connection_to_the_application_of_its_port_and_the_lifespan_to_the_first() -> None:
    public, management = RecordingApp(), RecordingApp()
    dispatcher = PortDispatcher({8000: public, 8001: management}, public)

    async def connect() -> None:
        await dispatcher({"type": "http", "server": ("127.0.0.1", 8001)}, nothing, discard)
        await dispatcher({"type": "http", "server": ("127.0.0.1", 8000)}, nothing, discard)
        await dispatcher({"type": "lifespan"}, nothing, discard)

    asyncio.run(connect())

    assert (public.received, management.received) == ([("http", 8000), ("lifespan", None)], [("http", 8001)])
