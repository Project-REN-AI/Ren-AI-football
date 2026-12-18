# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
import threading
from datetime import timedelta

from ingestion.domain.outbox_relay import OutboxRelay

IDLE_PAUSE = timedelta(seconds=1)
THREAD_NAME = "outbox-relay"

_logger = logging.getLogger(__name__)


class OutboxRelayLoop:
    """One thread, named ``outbox-relay``, that relays the events of the outbox with ``relay`` from ``start`` until
    ``stop``, pausing ``idle_pause`` when no event was relayed and after a failed attempt. A failure is logged and
    never ends the thread."""

    def __init__(self, relay: OutboxRelay, idle_pause: timedelta = IDLE_PAUSE) -> None:
        self._relay = relay
        self._idle_pause = idle_pause.total_seconds()
        self._stopped = threading.Event()
        self._thread = threading.Thread(target=self._loop, name=THREAD_NAME, daemon=True)

    def start(self) -> None:
        self._thread.start()

    def stop(self) -> None:
        """Ask the thread to stop after the events it holds and wait for it to end."""
        self._stopped.set()
        if self._thread.is_alive():
            self._thread.join()

    def _loop(self) -> None:
        while not self._stopped.is_set():
            if not self._relay_once():
                self._stopped.wait(self._idle_pause)

    def _relay_once(self) -> bool:
        try:
            relayed = self._relay.relay_next()
        except Exception:
            _logger.exception("outbox relay failed")
            return False
        return relayed > 0
