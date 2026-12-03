"""Independent scheduler monitoring (e.g. Healthchecks.io) integration."""

import logging
from typing import Optional
import requests

logger = logging.getLogger(__name__)


class MonitoringClient:
    """Sends lightweight start/success/fail pings to an external monitoring URL."""

    def __init__(self, ping_url: Optional[str], timeout_seconds: int = 10) -> None:
        self.ping_url = ping_url.rstrip("/") if ping_url else None
        self.timeout_seconds = timeout_seconds

    def ping_start(self) -> None:
        self._send("/start")

    def ping_success(self, message: str = "") -> None:
        self._send("", data=message)

    def ping_fail(self, message: str = "") -> None:
        self._send("/fail", data=message)

    def _send(self, suffix: str, data: str = "") -> None:
        if not self.ping_url:
            return
        url = f"{self.ping_url}{suffix}"
        try:
            requests.post(
                url,
                data=data.encode("utf-8")[:10000] if data else None,
                timeout=self.timeout_seconds,
            )
        except Exception as exc:
            logger.warning("Monitoring ping to %s failed: %s", suffix or "/", exc)
