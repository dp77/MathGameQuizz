"""Weekly leagues: players earn XP during an ISO week inside a group of up to 30 at their tier.
When a week ends, the top of each group moves up a tier and the bottom moves down."""
from __future__ import annotations

from datetime import date, datetime, timedelta, timezone

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from .db import ClosedWeek, LeagueMembership, User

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


def previous_week(now: datetime | None = None) -> str:
    now = now or datetime.now(timezone.utc)
    return week_of((now - timedelta(days=7)).date())


def tier_name(index: int) -> str:
    return TIERS[max(0, min(len(TIERS) - 1, index))]


def add_xp(db: Session, user: User, xp: int, week: str | None = None) -> None:
    if xp <= 0:
        return
    week = week or current_week()
    close_week_if_needed(db, week)
    m = db.scalar(select(LeagueMembership).where(LeagueMembership.user_id == user.id, LeagueMembership.week == week))
    if m is None:
        m = LeagueMembership(user_id=user.id, week=week, tier_index=user.tier_index,
                             group_id=_open_group(db, week, user.tier_index), xp=0)
        db.add(m)
    m.xp += xp


def _open_group(db: Session, week: str, tier: int) -> str:
    rows = db.execute(
        select(LeagueMembership.group_id, func.count())
        .where(LeagueMembership.week == week, LeagueMembership.tier_index == tier)
        .group_by(LeagueMembership.group_id)
    ).all()
    for group_id, count in sorted(rows):
        if count < GROUP_SIZE:
            return group_id
    return f"{week}-{tier}-{len(rows) + 1}"


def close_week_if_needed(db: Session, current: str) -> None:
    """Applies promotions and demotions for every earlier week that hasn't been closed yet."""
    open_weeks = db.scalars(
        select(LeagueMembership.week).where(LeagueMembership.week < current).distinct()
    ).all()
    closed = set(db.scalars(select(ClosedWeek.week)).all())
    for week in sorted(w for w in open_weeks if w not in closed):
        _close_week(db, week)


def _close_week(db: Session, week: str) -> None:
    members = db.scalars(select(LeagueMembership).where(LeagueMembership.week == week)).all()
    groups: dict[str, list[LeagueMembership]] = {}
    for m in members:
        groups.setdefault(m.group_id, []).append(m)
    for group in groups.values():
        if len(group) < MIN_GROUP_FOR_MOVES:
            continue
        ranked = sorted(group, key=lambda m: -m.xp)
        for m in ranked[:PROMOTE]:
            user = db.get(User, m.user_id)
            if user and user.tier_index == m.tier_index:
                user.tier_index = min(len(TIERS) - 1, m.tier_index + 1)
        for m in ranked[-DEMOTE:]:
            user = db.get(User, m.user_id)
            if user and user.tier_index == m.tier_index:
                user.tier_index = max(0, m.tier_index - 1)
    db.add(ClosedWeek(week=week))
