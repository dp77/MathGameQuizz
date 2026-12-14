"""Weekly leagues: players earn XP during an ISO week inside a group of up to 30 at their tier.
When a week ends, the top of each group moves up a tier and the bottom moves down."""
from __future__ import annotations

from datetime import date, datetime, timedelta, timezone
from typing import Any

from pymongo.errors import DuplicateKeyError

from .db import get_db, new_id

TIERS = ["Bronze", "Silver", "Gold", "Platinum", "Diamond"]
GROUP_SIZE = 30
PROMOTE = 5
DEMOTE = 5
MIN_GROUP_FOR_MOVES = 10


def week_of(d: date) -> str:
    year, week, _ = d.isocalendar()
    return f"{year}-W{week:02d}"


def current_week(now: datetime | None = None) -> str:
    return week_of((now or datetime.now(timezone.utc)).date())


def week_end(now: datetime | None = None) -> datetime:
    now = now or datetime.now(timezone.utc)
    monday = (now - timedelta(days=now.weekday())).replace(hour=0, minute=0, second=0, microsecond=0)
    return monday + timedelta(days=7)


def tier_name(index: int) -> str:
    return TIERS[max(0, min(len(TIERS) - 1, index))]


async def add_xp(user: dict[str, Any], xp: int, week: str | None = None) -> None:
    if xp <= 0:
        return
    db = get_db()
    week = week or current_week()
    await close_week_if_needed(week)
    key = {"user_id": user["_id"], "week": week}
    if await db.league_memberships.find_one(key) is None:
        tier = user.get("tier_index", 0)
        try:
            await db.league_memberships.insert_one(
                {"_id": new_id(), **key, "tier_index": tier, "group_id": await _open_group(week, tier), "xp": 0}
            )
        except DuplicateKeyError:
            pass  # another request created it first
    await db.league_memberships.update_one(key, {"$inc": {"xp": xp}})


async def _open_group(week: str, tier: int) -> str:
    cursor = await get_db().league_memberships.aggregate([
        {"$match": {"week": week, "tier_index": tier}},
        {"$group": {"_id": "$group_id", "count": {"$sum": 1}}},
        {"$sort": {"_id": 1}},
    ])
    groups = await cursor.to_list()
    for g in groups:
        if g["count"] < GROUP_SIZE:
            return g["_id"]
    return f"{week}-{tier}-{len(groups) + 1}"


async def close_week_if_needed(current: str) -> None:
    """Applies promotions and demotions for every earlier week that hasn't been closed yet."""
    db = get_db()
    weeks = await db.league_memberships.distinct("week", {"week": {"$lt": current}})
    if not weeks:
        return
    closed = set(await db.closed_weeks.distinct("_id"))
    for week in sorted(w for w in weeks if w not in closed):
        try:
            await db.closed_weeks.insert_one({"_id": week})  # claim it so only one request applies it
        except DuplicateKeyError:
            continue
        await _close_week(week)


async def _close_week(week: str) -> None:
    db = get_db()
    members = await db.league_memberships.find({"week": week}).to_list()
    groups: dict[str, list[dict[str, Any]]] = {}
    for m in members:
        groups.setdefault(m["group_id"], []).append(m)
    for group in groups.values():
        if len(group) < MIN_GROUP_FOR_MOVES:
            continue
        ranked = sorted(group, key=lambda m: -m["xp"])
        for m in ranked[:PROMOTE]:
            if m["tier_index"] < len(TIERS) - 1:
                await db.users.update_one({"_id": m["user_id"], "tier_index": m["tier_index"]},
                                          {"$set": {"tier_index": m["tier_index"] + 1}})
        for m in ranked[-DEMOTE:]:
            if m["tier_index"] > 0:
                await db.users.update_one({"_id": m["user_id"], "tier_index": m["tier_index"]},
                                          {"$set": {"tier_index": m["tier_index"] - 1}})
