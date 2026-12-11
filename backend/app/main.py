from __future__ import annotations

import asyncio
import random
import secrets
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone

from fastapi import Depends, FastAPI, HTTPException, Query, WebSocket, WebSocketDisconnect
from sqlalchemy import func, or_, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session
from starlette.concurrency import run_in_threadpool

from . import schemas as s
from .auth import current_user, get_db, hash_token, new_token, user_for_token
from .config import settings
from .db import Challenge, FriendRequest, Friendship, Match, Score, SessionLocal, User, init_db, utcnow
from .duels import Player, _new_code, hub
from .leagues import DEMOTE, PROMOTE, add_xp, close_week_if_needed, current_week, tier_name, week_end


@asynccontextmanager
async def lifespan(_: FastAPI):
    init_db()
    task = asyncio.create_task(hub.matchmaker_loop())
    yield
    task.cancel()


app = FastAPI(title="MathGameQuizz API", version="1.0.0", lifespan=lifespan)


def user_out(u: User) -> s.UserOut:
    return s.UserOut(id=u.id, username=u.username, rating=u.rating, tier=tier_name(u.tier_index))


@app.get("/health")
def health() -> dict:
    return {"ok": True}


# ---------- accounts ----------

@app.post("/auth/guest", response_model=s.AuthOut)
def guest(body: s.GuestIn, db: Session = Depends(get_db)):
    name = body.username
    if name is None:
        for _ in range(20):
            candidate = f"player{random.randint(1000, 99999)}"
            if not db.scalar(select(User).where(User.username_lower == candidate)):
                name = candidate
                break
    elif db.scalar(select(User).where(User.username_lower == name.lower())):
        raise HTTPException(409, "That name is taken")
    token = new_token()
    user = User(username=name, username_lower=name.lower(), token_hash=hash_token(token))
    db.add(user)
    db.commit()
    return s.AuthOut(token=token, user=user_out(user))


@app.get("/me", response_model=s.UserOut)
def me(user: User = Depends(current_user)):
    return user_out(user)


@app.patch("/me", response_model=s.UserOut)
def rename(body: s.UsernameIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    user = db.merge(user)
    taken = db.scalar(select(User).where(User.username_lower == body.username.lower(), User.id != user.id))
    if taken:
        raise HTTPException(409, "That name is taken")
    user.username, user.username_lower = body.username, body.username.lower()
    db.commit()
    return user_out(user)


# ---------- scores ----------

BOARD_MODES = {"sprint", "daily", "grid", "recall"}


def plausible(sc: s.ScoreIn) -> bool:
    if sc.mode == "sprint":
        return sc.duration_ms <= 70_000 and sc.correct <= sc.duration_ms / 300 + 2 and sc.score <= max(1, sc.correct) * 40
    if sc.mode == "daily":
        return sc.day is not None and sc.score <= 4_000
    if sc.mode == "grid":
        return sc.correct <= 1 and sc.score <= 7 * 60
    if sc.mode == "recall":
        return sc.correct <= 5 and sc.score <= 5 * 70
    return False


@app.post("/scores", response_model=s.ScoreOut)
def submit_score(body: s.ScoreIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    if body.mode not in BOARD_MODES:
        raise HTTPException(422, "Unknown mode")
    if not plausible(body):
        return s.ScoreOut(accepted=False)
    user = db.merge(user)
    if body.mode == "daily" and db.scalar(
        select(Score).where(Score.user_id == user.id, Score.mode == "daily", Score.day == body.day)
    ):
        return s.ScoreOut(accepted=False)  # only the first daily workout of a day counts
    xp = max(1, min(50, body.score // 20)) + (20 if body.mode == "daily" else 0)
    week = current_week()
    db.add(Score(user_id=user.id, mode=body.mode, score=body.score, correct=body.correct, wrong=body.wrong,
                 duration_ms=body.duration_ms, day=body.day, week=week, xp=xp))
    add_xp(db, user, xp, week)
    db.commit()
    return s.ScoreOut(accepted=True, xp=xp)


@app.get("/leaderboard", response_model=s.LeaderboardOut)
def leaderboard(
    board: str = Query(pattern="^(sprint|daily|grid|recall|rating)$"),
    period: str = Query(default="week", pattern="^(today|week|all)$"),
    day: str | None = Query(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$"),
    user: User = Depends(current_user),
    db: Session = Depends(get_db),
):
    if board == "rating":
        rows = db.execute(select(User.id, User.username, User.rating).order_by(User.rating.desc(), User.created_at)).all()
    else:
        q = select(Score.user_id, User.username, func.max(Score.score)).join(User, User.id == Score.user_id).where(Score.mode == board)
        if period == "week":
            q = q.where(Score.week == current_week())
        elif period == "today":
            q = q.where(Score.day == (day or datetime.now(timezone.utc).date().isoformat()))
        rows = db.execute(q.group_by(Score.user_id, User.username).order_by(func.max(Score.score).desc())).all()
    entries, me_entry = [], None
    rank, last_value = 0, None
    for i, (uid, name, value) in enumerate(rows, start=1):
        if value != last_value:
            rank, last_value = i, value
        e = s.LeaderboardEntry(rank=rank, user_id=uid, username=name, value=value)
        if i <= 50:
            entries.append(e)
        if uid == user.id:
            me_entry = e
    return s.LeaderboardOut(board=board, period=period, entries=entries, me=me_entry)


# ---------- leagues ----------

@app.get("/league", response_model=s.LeagueOut)
def league(user: User = Depends(current_user), db: Session = Depends(get_db)):
    from .db import LeagueMembership

    week = current_week()
    close_week_if_needed(db, week)
    db.commit()
    user = db.merge(user)
    db.refresh(user)
    mine = db.scalar(select(LeagueMembership).where(LeagueMembership.user_id == user.id, LeagueMembership.week == week))
    members: list[s.LeagueMember] = []
    tier = user.tier_index
    if mine is not None:
        tier = mine.tier_index
        rows = db.execute(
            select(LeagueMembership.user_id, User.username, LeagueMembership.xp)
            .join(User, User.id == LeagueMembership.user_id)
            .where(LeagueMembership.group_id == mine.group_id)
            .order_by(LeagueMembership.xp.desc())
        ).all()
        members = [s.LeagueMember(rank=i, user_id=u, username=n, xp=x) for i, (u, n, x) in enumerate(rows, start=1)]
    return s.LeagueOut(tier=tier_name(tier), tier_index=tier, week=week, members=members,
                       promote=PROMOTE, demote=DEMOTE, ends_at=week_end().isoformat())


# ---------- friends ----------

def _friend_ids(db: Session, user_id: str) -> set[str]:
    return set(db.scalars(select(Friendship.friend_id).where(Friendship.user_id == user_id)).all())


@app.get("/friends", response_model=s.FriendsOut)
def friends(user: User = Depends(current_user), db: Session = Depends(get_db)):
    ids = _friend_ids(db, user.id)
    friend_users = db.scalars(select(User).where(User.id.in_(ids)).order_by(User.username_lower)).all() if ids else []
    incoming = db.scalars(select(FriendRequest).where(FriendRequest.to_id == user.id)).all()
    outgoing = db.scalars(select(FriendRequest).where(FriendRequest.from_id == user.id)).all()
    return s.FriendsOut(
        friends=[user_out(u) for u in friend_users],
        incoming=[s.FriendRequestOut(id=r.id, user=user_out(db.get(User, r.from_id))) for r in incoming],
        outgoing=[s.FriendRequestOut(id=r.id, user=user_out(db.get(User, r.to_id))) for r in outgoing],
    )


def _make_friends(db: Session, a: str, b: str) -> None:
    for x, y in ((a, b), (b, a)):
        if not db.scalar(select(Friendship).where(Friendship.user_id == x, Friendship.friend_id == y)):
            db.add(Friendship(user_id=x, friend_id=y))


@app.post("/friends/requests", response_model=s.FriendRequestResult)
def add_friend(body: s.UsernameIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    other = db.scalar(select(User).where(User.username_lower == body.username.lower()))
    if other is None:
        raise HTTPException(404, "No player with that name")
    if other.id == user.id:
        raise HTTPException(400, "That's you")
    if other.id in _friend_ids(db, user.id):
        return s.FriendRequestResult(status="already_friends")
    reverse = db.scalar(select(FriendRequest).where(FriendRequest.from_id == other.id, FriendRequest.to_id == user.id))
    if reverse is not None:  # they already asked: accept straight away
        db.delete(reverse)
        _make_friends(db, user.id, other.id)
        db.commit()
        return s.FriendRequestResult(status="accepted")
    try:
        db.add(FriendRequest(from_id=user.id, to_id=other.id))
        db.commit()
    except IntegrityError:
        db.rollback()
    return s.FriendRequestResult(status="sent")


@app.post("/friends/requests/{request_id}/accept")
def accept_friend(request_id: str, user: User = Depends(current_user), db: Session = Depends(get_db)):
    r = db.get(FriendRequest, request_id)
    if r is None or r.to_id != user.id:
        raise HTTPException(404, "Request not found")
    _make_friends(db, r.from_id, r.to_id)
    db.delete(r)
    db.commit()
    return {}


@app.delete("/friends/requests/{request_id}")
def decline_friend(request_id: str, user: User = Depends(current_user), db: Session = Depends(get_db)):
    r = db.get(FriendRequest, request_id)
    if r is None or user.id not in (r.to_id, r.from_id):
        raise HTTPException(404, "Request not found")
    db.delete(r)
    db.commit()
    return {}


@app.delete("/friends/{friend_id}")
def remove_friend(friend_id: str, user: User = Depends(current_user), db: Session = Depends(get_db)):
    for f in db.scalars(select(Friendship).where(
        or_((Friendship.user_id == user.id) & (Friendship.friend_id == friend_id),
            (Friendship.user_id == friend_id) & (Friendship.friend_id == user.id))
    )).all():
        db.delete(f)
    db.commit()
    return {}


# ---------- challenges ----------

def challenge_out(db: Session, c: Challenge) -> s.ChallengeOut:
    return s.ChallengeOut(id=c.id, code=c.code, from_=user_out(db.get(User, c.from_id)),
                          to=user_out(db.get(User, c.to_id)), created_at=c.created_at.isoformat() + "Z")


@app.post("/challenges", response_model=s.ChallengeOut, response_model_by_alias=True)
def create_challenge(body: s.ChallengeIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    if body.user_id not in _friend_ids(db, user.id):
        raise HTTPException(403, "You can only challenge friends")
    code = _new_code()
    while db.scalar(select(Challenge).where(Challenge.code == code)):
        code = _new_code()
    c = Challenge(code=code, from_id=user.id, to_id=body.user_id)
    db.add(c)
    db.commit()
    return challenge_out(db, c)


@app.get("/challenges", response_model=s.ChallengesOut, response_model_by_alias=True)
def list_challenges(user: User = Depends(current_user), db: Session = Depends(get_db)):
    since = utcnow() - timedelta(minutes=settings.challenge_ttl_minutes)
    base = select(Challenge).where(Challenge.active.is_(True), Challenge.created_at >= since).order_by(Challenge.created_at.desc())
    return s.ChallengesOut(
        incoming=[challenge_out(db, c) for c in db.scalars(base.where(Challenge.to_id == user.id)).all()],
        outgoing=[challenge_out(db, c) for c in db.scalars(base.where(Challenge.from_id == user.id)).all()],
    )


@app.delete("/challenges/{challenge_id}")
def cancel_challenge(challenge_id: str, user: User = Depends(current_user), db: Session = Depends(get_db)):
    c = db.get(Challenge, challenge_id)
    if c is None or user.id not in (c.from_id, c.to_id):
        raise HTTPException(404, "Challenge not found")
    c.active = False
    db.commit()
    return {}


# ---------- match history ----------

@app.get("/matches", response_model=s.MatchesOut)
def matches(user: User = Depends(current_user), db: Session = Depends(get_db)):
    rows = db.scalars(
        select(Match).where(or_(Match.player1_id == user.id, Match.player2_id == user.id))
        .order_by(Match.ended_at.desc()).limit(20)
    ).all()
    out = []
    for m in rows:
        first = m.player1_id == user.id
        mine, theirs = (m.score1, m.score2) if first else (m.score2, m.score1)
        opponent = db.get(User, m.player2_id if first else m.player1_id)
        if m.forfeit_by:
            outcome = "loss" if m.forfeit_by == user.id else "win"
        else:
            outcome = "win" if mine > theirs else "loss" if mine < theirs else "draw"
        out.append(s.MatchOut(id=m.id, opponent=opponent.username if opponent else "?", you=mine, opponent_score=theirs,
                              outcome=outcome, rating_change=m.change1 if first else m.change2, ranked=m.ranked,
                              ended_at=m.ended_at.isoformat() + "Z"))
    return s.MatchesOut(matches=out)


# ---------- duels ----------

def _load_user(token: str | None) -> User | None:
    with SessionLocal() as db:
        return user_for_token(db, token)


@app.websocket("/ws/duel")
async def duel_socket(ws: WebSocket, token: str | None = None, queue: str | None = None, room: str | None = None):
    await ws.accept()
    user = await run_in_threadpool(_load_user, token)
    if user is None:
        await ws.send_json({"type": "error", "message": "Sign in again: this profile isn't recognised"})
        await ws.close(code=4401)
        return
    p = Player(ws=ws, user_id=user.id, username=user.username, rating=user.rating, tier_index=user.tier_index)
    if queue == "ranked":
        await hub.join_queue(p)
    elif room:
        if not await hub.open_room(p, None if room.lower() == "new" else room.upper()):
            await ws.send_json({"type": "error", "message": "That room code isn't open"})
            await ws.close(code=4404)
            return
    else:
        await ws.send_json({"type": "error", "message": "Choose ranked or a room"})
        await ws.close(code=4400)
        return

    async def receive() -> None:
        while True:
            msg = await ws.receive_json()
            if p.match is not None and isinstance(msg, dict):
                await p.match.on_message(p, msg)

    receiver = asyncio.create_task(receive())
    finished = asyncio.create_task(p.done.wait())
    try:
        await asyncio.wait({receiver, finished}, return_when=asyncio.FIRST_COMPLETED)
    except WebSocketDisconnect:
        pass
    finally:
        receiver.cancel()
        finished.cancel()
        if not p.done.is_set():
            await hub.leave(p)  # disconnected early: leave the queue or forfeit the match
        try:
            await ws.close()
        except Exception:
            pass
