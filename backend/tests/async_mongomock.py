"""An in-memory stand-in for PyMongo's async database, built on mongomock, so the tests run without a
MongoDB server. It covers only the calls the app makes. Set MGQ_TEST_MONGODB_URL to test against a real server."""
from __future__ import annotations

from typing import Any

import mongomock


class AsyncCursor:
    def __init__(self, cursor: Any) -> None:
        self._cursor = cursor

    def sort(self, key: Any, direction: Any = None) -> "AsyncCursor":
        self._cursor = self._cursor.sort(key, direction) if direction is not None else self._cursor.sort(key)
        return self

    def limit(self, n: int) -> "AsyncCursor":
        self._cursor = self._cursor.limit(n)
        return self

    async def to_list(self, length: int | None = None) -> list[dict]:
        docs = list(self._cursor)
        return docs if length is None else docs[:length]


class AsyncCollection:
    def __init__(self, coll: Any) -> None:
        self._c = coll

    def find(self, *args: Any, **kwargs: Any) -> AsyncCursor:
        return AsyncCursor(self._c.find(*args, **kwargs))

    async def aggregate(self, pipeline: list, **kwargs: Any) -> AsyncCursor:
        return AsyncCursor(self._c.aggregate(pipeline, **kwargs))

    def __getattr__(self, name: str) -> Any:
        method = getattr(self._c, name)

        async def call(*args: Any, **kwargs: Any) -> Any:
            return method(*args, **kwargs)

        return call


class AsyncDatabase:
    def __init__(self, name: str = "mgq_test") -> None:
        self._db = mongomock.MongoClient()[name]

    def __getattr__(self, name: str) -> AsyncCollection:
        return AsyncCollection(self._db[name])

    __getitem__ = __getattr__
