"""Redis lease + final-result cache keyed by "<jobId>:<attemptNo>".

Generic version of the STT idempotency store, parameterised by the pydantic
adapter that parses a cached final result. Used by the photo job worker so a
redelivered request republishes the cached result instead of reprocessing.
"""

from __future__ import annotations

import asyncio
import time
from abc import ABC, abstractmethod
from typing import Any, Generic, TypeVar

from pydantic import BaseModel, TypeAdapter, ValidationError

ResultT = TypeVar("ResultT", bound=BaseModel)


class ResultLeaseStore(ABC, Generic[ResultT]):
    @abstractmethod
    async def get_result(self, key: str) -> ResultT | None:
        """Return a previously completed result, if any."""

    @abstractmethod
    async def acquire(self, key: str, token: str, ttl_seconds: int) -> bool:
        """Acquire a lease for one jobId + attemptNo."""

    @abstractmethod
    async def extend(self, key: str, token: str, ttl_seconds: int) -> bool:
        """Extend a lease only when the caller still owns it."""

    @abstractmethod
    async def save_result_if_owner(
        self, key: str, token: str, result: ResultT, ttl_seconds: int
    ) -> bool:
        """Cache the final event only while the caller owns the lease."""

    @abstractmethod
    async def release(self, key: str, token: str) -> None:
        """Release a caller-owned lease."""

    @abstractmethod
    async def record_delivery(self, key: str, ttl_seconds: int) -> int:
        """Count one processing start for this attempt and return the total."""

    async def ping(self) -> None:
        """Check the backing store is reachable."""

    async def close(self) -> None:
        """Close backing resources."""


class RedisResultLeaseStore(ResultLeaseStore[ResultT]):
    _EXTEND_SCRIPT = """
    if redis.call('get', KEYS[1]) == ARGV[1] then
      return redis.call('expire', KEYS[1], ARGV[2])
    end
    return 0
    """
    _RELEASE_SCRIPT = """
    if redis.call('get', KEYS[1]) == ARGV[1] then
      return redis.call('del', KEYS[1])
    end
    return 0
    """
    _SAVE_RESULT_SCRIPT = """
    if redis.call('get', KEYS[1]) == ARGV[1] then
      redis.call('set', KEYS[2], ARGV[2], 'EX', ARGV[3])
      return 1
    end
    return 0
    """

    def __init__(
        self,
        *,
        adapter: TypeAdapter[Any],
        host: str,
        port: int,
        password: str | None,
        prefix: str,
    ) -> None:
        try:
            from redis.asyncio import Redis
        except ImportError as exc:  # pragma: no cover - deployment dependency guard
            raise RuntimeError("Redis dependency is unavailable") from exc
        self._adapter = adapter
        self._redis = Redis(
            host=host,
            port=port,
            password=password,
            decode_responses=True,
        )
        self._prefix = prefix.rstrip(":")

    def _lease_key(self, key: str) -> str:
        return f"{self._prefix}:{key}:lease"

    def _result_key(self, key: str) -> str:
        return f"{self._prefix}:{key}:result"

    def _delivery_key(self, key: str) -> str:
        return f"{self._prefix}:{key}:deliveries"

    async def ping(self) -> None:
        await self._redis.ping()

    async def record_delivery(self, key: str, ttl_seconds: int) -> int:
        delivery_key = self._delivery_key(key)
        count = await self._redis.incr(delivery_key)
        await self._redis.expire(delivery_key, ttl_seconds)
        return int(count)

    async def get_result(self, key: str) -> ResultT | None:
        cache_key = self._result_key(key)
        payload = await self._redis.get(cache_key)
        if payload is None:
            return None
        try:
            return self._adapter.validate_json(payload)
        except ValidationError:
            await self._redis.delete(cache_key)
            return None

    async def acquire(self, key: str, token: str, ttl_seconds: int) -> bool:
        return bool(
            await self._redis.set(
                self._lease_key(key), token, ex=ttl_seconds, nx=True
            )
        )

    async def extend(self, key: str, token: str, ttl_seconds: int) -> bool:
        return bool(
            await self._redis.eval(
                self._EXTEND_SCRIPT, 1, self._lease_key(key), token, ttl_seconds
            )
        )

    async def save_result_if_owner(
        self, key: str, token: str, result: ResultT, ttl_seconds: int
    ) -> bool:
        return bool(
            await self._redis.eval(
                self._SAVE_RESULT_SCRIPT,
                2,
                self._lease_key(key),
                self._result_key(key),
                token,
                result.model_dump_json(),
                ttl_seconds,
            )
        )

    async def release(self, key: str, token: str) -> None:
        await self._redis.eval(self._RELEASE_SCRIPT, 1, self._lease_key(key), token)

    async def close(self) -> None:
        await self._redis.aclose()


class InMemoryResultLeaseStore(ResultLeaseStore[ResultT]):
    """Single-process store for tests."""

    def __init__(self) -> None:
        self._lock = asyncio.Lock()
        self._leases: dict[str, tuple[str, float]] = {}
        self._results: dict[str, tuple[ResultT, float]] = {}
        self._deliveries: dict[str, int] = {}

    async def get_result(self, key: str) -> ResultT | None:
        async with self._lock:
            entry = self._results.get(key)
            if entry is None:
                return None
            result, expires_at = entry
            if expires_at <= time.monotonic():
                self._results.pop(key, None)
                return None
            return result

    async def acquire(self, key: str, token: str, ttl_seconds: int) -> bool:
        async with self._lock:
            current = self._leases.get(key)
            if current is not None and current[1] > time.monotonic():
                return False
            self._leases[key] = (token, time.monotonic() + ttl_seconds)
            return True

    async def extend(self, key: str, token: str, ttl_seconds: int) -> bool:
        async with self._lock:
            current = self._leases.get(key)
            if current is None or current[0] != token:
                return False
            self._leases[key] = (token, time.monotonic() + ttl_seconds)
            return True

    async def save_result_if_owner(
        self, key: str, token: str, result: ResultT, ttl_seconds: int
    ) -> bool:
        async with self._lock:
            current = self._leases.get(key)
            if current is None or current[0] != token:
                return False
            self._results[key] = (result, time.monotonic() + ttl_seconds)
            return True

    async def release(self, key: str, token: str) -> None:
        async with self._lock:
            current = self._leases.get(key)
            if current is not None and current[0] == token:
                self._leases.pop(key, None)

    async def record_delivery(self, key: str, ttl_seconds: int) -> int:
        async with self._lock:
            self._deliveries[key] = self._deliveries.get(key, 0) + 1
            return self._deliveries[key]
