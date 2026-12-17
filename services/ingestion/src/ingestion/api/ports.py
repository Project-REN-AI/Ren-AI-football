# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Mapping

from starlette.types import ASGIApp, Receive, Scope, Send


class PortDispatcher:
    """ASGI application that hands each connection to the application of the local port it reached, by
    ``apps``, and the lifespan to ``lifespan_app``, so that one server serves the public and the management ports."""

    def __init__(self, apps: Mapping[int, ASGIApp], lifespan_app: ASGIApp) -> None:
        self._apps = dict(apps)
        self._lifespan_app = lifespan_app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] == "lifespan":
            await self._lifespan_app(scope, receive, send)
            return
        _, port = scope["server"]
        await self._apps[port](scope, receive, send)
