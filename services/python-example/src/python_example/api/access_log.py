# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging

from starlette import status
from starlette.types import ASGIApp, Message, Receive, Scope, Send

_logger = logging.getLogger(__name__)


class AccessLogMiddleware:
    """Log one ``request completed`` line per HTTP request with its method, path and status.

    Never logs the query string, headers or body.
    """

    def __init__(self, app: ASGIApp) -> None:
        self._app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self._app(scope, receive, send)
            return
        status_code = status.HTTP_500_INTERNAL_SERVER_ERROR

        async def send_capturing_status(message: Message) -> None:
            nonlocal status_code
            if message["type"] == "http.response.start":
                status_code = message["status"]
            await send(message)

        try:
            await self._app(scope, receive, send_capturing_status)
        finally:
            _logger.info(
                "request completed",
                extra={
                    "http.request.method": scope["method"],
                    "url.path": scope["path"],
                    "http.response.status_code": status_code,
                },
            )
