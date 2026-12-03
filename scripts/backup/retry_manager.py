"""Retry manager with exponential backoff and jitter for transient failures."""

import logging
import random
import time
from typing import Callable, Tuple, Type, TypeVar

T = TypeVar("T")
logger = logging.getLogger(__name__)


class FatalBackupError(Exception):
    """Raised when an error is non-retryable (e.g., revoked OAuth token, bad config)."""


def retry_with_backoff(
    operation: Callable[[], T],
    max_retries: int = 4,
    base_delay_seconds: float = 2.0,
    max_delay_seconds: float = 60.0,
    retryable_exceptions: Tuple[Type[BaseException], ...] = (Exception,),
    operation_name: str = "operation",
) -> T:
    """Execute operation with exponential backoff + jitter up to max_retries."""
    attempt = 0
    while True:
        try:
            return operation()
        except FatalBackupError:
            raise
        except retryable_exceptions as exc:
            if attempt >= max_retries:
                logger.error("%s failed after %d retries: %s", operation_name, max_retries, exc)
                raise
            attempt += 1
            delay = min(max_delay_seconds, base_delay_seconds * (2 ** (attempt - 1)))
            jitter = random.uniform(0, delay * 0.25)
            sleep_for = delay + jitter
            logger.warning(
                "%s failed (attempt %d/%d): %s. Retrying in %.2fs...",
                operation_name,
                attempt,
                max_retries,
                exc,
                sleep_for,
            )
            time.sleep(sleep_for)
