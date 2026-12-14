"""MongoDB access through PyMongo's async client.

Documents use a string `_id` (a uuid4 hex) so ids in the API stay plain strings.

Collections:
  users               username, username_lower, token_hashes [..], google_sub, email, rating, tier_index, created_at
  scores              user_id, mode, score, correct, wrong, duration_ms, day, week, xp, created_at
  daily_claims        _id = "<user_id>:<day>"; makes "one daily workout per day" atomic
  friend_requests     from_id, to_id, created_at
  friendships         user_id, friend_id (stored once per direction)
  challenges          code, from_id, to_id, created_at, active
  matches             players [id1, id2], scores [s1, s2], changes [c1, c2], ranked, forfeit_by, ended_at
  league_memberships  user_id, week, tier_index, group_id, xp
  closed_weeks        _id = ISO week; claimed before a week's promotions are applied
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Any

from pymongo import ASCENDING, DESCENDING, AsyncMongoClient

from .config import settings

_client: Any = None
_db: Any = None


def utcnow() -> datetime:
    # Naive UTC at millisecond precision, matching what MongoDB stores and PyMongo returns.
    now = datetime.now(timezone.utc).replace(tzinfo=None)
    return now.replace(microsecond=now.microsecond // 1000 * 1000)


def new_id() -> str:
    return uuid.uuid4().hex


def get_db() -> Any:
    if _db is None:
        raise RuntimeError("Database not connected")
    return _db


def use_database(db: Any) -> None:
    """Points the app at an existing database object (tests use this)."""
    global _db
    _db = db


async def connect() -> None:
    """Opens the MongoDB connection unless a database was already set, then makes sure indexes exist."""
    global _client, _db
    if _db is None:
        _client = AsyncMongoClient(settings.mongodb_url, tz_aware=False)
        _db = _client[settings.mongodb_db]
    await ensure_indexes(_db)


async def disconnect() -> None:
    global _client, _db
    if _client is not None:
        await _client.close()
        _client, _db = None, None


async def ensure_indexes(db: Any) -> None:
    await db.users.create_index("username_lower", unique=True)
    await db.users.create_index("token_hashes", unique=True)  # one entry per signed-in device
    await db.users.create_index("google_sub", unique=True, sparse=True)
    await db.users.create_index([("rating", DESCENDING), ("created_at", ASCENDING)])

    await db.scores.create_index([("mode", ASCENDING), ("week", ASCENDING), ("score", DESCENDING)])
    await db.scores.create_index([("mode", ASCENDING), ("day", ASCENDING), ("score", DESCENDING)])
    await db.scores.create_index([("mode", ASCENDING), ("score", DESCENDING)])

    await db.friend_requests.create_index([("from_id", ASCENDING), ("to_id", ASCENDING)], unique=True)
    await db.friend_requests.create_index("to_id")
    await db.friendships.create_index([("user_id", ASCENDING), ("friend_id", ASCENDING)], unique=True)

    await db.challenges.create_index("code", unique=True)
    await db.challenges.create_index([("to_id", ASCENDING), ("created_at", DESCENDING)])
    await db.challenges.create_index([("from_id", ASCENDING), ("created_at", DESCENDING)])

    await db.matches.create_index([("players", ASCENDING), ("ended_at", DESCENDING)])

    await db.league_memberships.create_index([("user_id", ASCENDING), ("week", ASCENDING)], unique=True)
    await db.league_memberships.create_index([("week", ASCENDING), ("tier_index", ASCENDING), ("group_id", ASCENDING)])
    await db.league_memberships.create_index([("group_id", ASCENDING), ("xp", DESCENDING)])
