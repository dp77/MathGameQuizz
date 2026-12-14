from __future__ import annotations

import asyncio
import random
import re
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from typing import Any

from fastapi import Depends, FastAPI, Header, HTTPException, Query, WebSocket, WebSocketDisconnect
from pymongo import DESCENDING
from pymongo.errors import DuplicateKeyError

from . import google_auth
from . import schemas as s
from .auth import current_user, hash_token, new_token, user_for_token
from .config import settings
from .db import connect, disconnect, get_db, new_id, utcnow
from .duels import Player, new_code, hub
from .leagues import DEMOTE, PROMOTE, add_xp, close_week_if_needed, current_week, tier_name, week_end

User = dict[str, Any]


@asynccontextmanager
async def lifespan(_: FastAPI):
    await connect()
    task = asyncio.create_task(hub.matchmaker_loop())
    yield
    task.cancel()
    await disconnect()


app = FastAPI(title="MathGameQuizz API", version="1.1.0", lifespan=lifespan)


def user_out(u: User) -> s.UserOut:
    return s.UserOut(id=u["_id"], username=u["username"], rating=u.get("rating", 1000),
                     tier=tier_name(u.get("tier_index", 0)), google_linked=bool(u.get("google_sub")))


async def users_by_id(ids: list[str]) -> dict[str, User]:
    docs = await get_db().users.find({"_id": {"$in": list(set(ids))}}).to_list()
    return {d["_id"]: d for d in docs}


@app.get("/health")
async def health() -> dict:
    return {"ok": True}


# ---------- accounts ----------

async def _name_taken(name: str, except_id: str | None = None) -> bool:
    query: dict[str, Any] = {"username_lower": name.lower()}
    if except_id:
        query["_id"] = {"$ne": except_id}
    return await get_db().users.find_one(query, {"_id": 1}) is not None


async def _free_name(base: str | None) -> str:
    """A free player name built from [base] (e.g. a Google display name), or player12345."""
    stem = re.sub(r"[^A-Za-z0-9_]", "", (base or "").replace(" ", "_"))[:14]
    if len(stem) >= 3 and not await _name_taken(stem):
        return stem
    for _ in range(30):
        candidate = f"{stem}{random.randint(100, 99999)}" if len(stem) >= 3 else f"player{random.randint(1000, 99999)}"
        if not await _name_taken(candidate):
            return candidate
    return f"player{new_id()[:10]}"


async def _create_user(name: str, **extra: Any) -> tuple[str, User]:
    token = new_token()
    user = {"_id": new_id(), "username": name, "username_lower": name.lower(), "token_hashes": [hash_token(token)],
            "rating": 1000, "tier_index": 0, "created_at": utcnow(), **extra}
    await get_db().users.insert_one(user)
    return token, user


async def _add_token(user: User) -> str:
    token = new_token()
    await get_db().users.update_one({"_id": user["_id"]}, {"$push": {"token_hashes": hash_token(token)}})
    return token


@app.post("/auth/guest", response_model=s.AuthOut)
async def guest(body: s.GuestIn):
    if body.username is not None and await _name_taken(body.username):
        raise HTTPException(409, "That name is taken")
    name = body.username or await _free_name(None)
    try:
        token, user = await _create_user(name)
    except DuplicateKeyError:
        raise HTTPException(409, "That name is taken")
    return s.AuthOut(token=token, user=user_out(user))


@app.post("/auth/google", response_model=s.AuthOut)
async def google_sign_in(body: s.GoogleIn, authorization: str | None = Header(default=None)):
    """Signs in with a Google ID token. Sent with a guest's own token, it links Google to that profile instead,
    so the guest keeps their rating, friends and league place."""
    identity = await google_auth.verify(body.id_token)
    db = get_db()
    owner = await db.users.find_one({"google_sub": identity.sub})
    caller = await user_for_token(authorization.removeprefix("Bearer ").strip()) if authorization else None

    if caller is not None:
        if owner is not None and owner["_id"] != caller["_id"]:
            raise HTTPException(409, "That Google account already has its own profile. Sign out, then sign in with Google to use it.")
        if caller.get("google_sub") not in (None, identity.sub):
            raise HTTPException(409, "This profile is already linked to a different Google account")
        await db.users.update_one({"_id": caller["_id"]}, {"$set": {"google_sub": identity.sub, "email": identity.email}})
        caller["google_sub"] = identity.sub
        return s.AuthOut(token=await _add_token(caller), user=user_out(caller))

    if owner is not None:
        return s.AuthOut(token=await _add_token(owner), user=user_out(owner))
    for _ in range(3):
        try:
            token, user = await _create_user(await _free_name(identity.name), google_sub=identity.sub, email=identity.email)
            return s.AuthOut(token=token, user=user_out(user))
        except DuplicateKeyError:
            owner = await db.users.find_one({"google_sub": identity.sub})
            if owner is not None:  # created by a request that ran at the same time
                return s.AuthOut(token=await _add_token(owner), user=user_out(owner))
    raise HTTPException(500, "Couldn't create the profile. Try again.")


@app.post("/auth/logout")
async def logout(authorization: str | None = Header(default=None), user: User = Depends(current_user)):
    token = authorization.removeprefix("Bearer ").strip() if authorization else ""
    await get_db().users.update_one({"_id": user["_id"]}, {"$pull": {"token_hashes": hash_token(token)}})
    return {}


@app.get("/me", response_model=s.UserOut)
async def me(user: User = Depends(current_user)):
    return user_out(user)


@app.patch("/me", response_model=s.UserOut)
async def rename(body: s.UsernameIn, user: User = Depends(current_user)):
    if await _name_taken(body.username, except_id=user["_id"]):
        raise HTTPException(409, "That name is taken")
    try:
        await get_db().users.update_one(
            {"_id": user["_id"]}, {"$set": {"username": body.username, "username_lower": body.username.lower()}}
        )
    except DuplicateKeyError:
        raise HTTPException(409, "That name is taken")
    user["username"] = body.username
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
async def submit_score(body: s.ScoreIn, user: User = Depends(current_user)):
    if body.mode not in BOARD_MODES:
        raise HTTPException(422, "Unknown mode")
    if not plausible(body):
        return s.ScoreOut(accepted=False)
    db = get_db()
    if body.mode == "daily":
        try:  # only the first daily workout of a day counts
            await db.daily_claims.insert_one({"_id": f"{user['_id']}:{body.day}", "created_at": utcnow()})
        except DuplicateKeyError:
            return s.ScoreOut(accepted=False)
    xp = max(1, min(50, body.score // 20)) + (20 if body.mode == "daily" else 0)
    week = current_week()
    await db.scores.insert_one({
        "_id": new_id(), "user_id": user["_id"], "mode": body.mode, "score": body.score, "correct": body.correct,
        "wrong": body.wrong, "duration_ms": body.duration_ms, "day": body.day, "week": week, "xp": xp,
        "created_at": utcnow(),
    })
    await add_xp(user, xp, week)
    return s.ScoreOut(accepted=True, xp=xp)


@app.get("/leaderboard", response_model=s.LeaderboardOut)
async def leaderboard(
    board: str = Query(pattern="^(sprint|daily|grid|recall|rating)$"),
    period: str = Query(default="week", pattern="^(today|week|all)$"),
    day: str | None = Query(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$"),
    user: User = Depends(current_user),
):
    db = get_db()
    if board == "rating":
        docs = await db.users.find({}, {"username": 1, "rating": 1}).sort(
            [("rating", DESCENDING), ("created_at", 1)]).to_list()
        rows = [(d["_id"], d["username"], d.get("rating", 1000)) for d in docs]
    else:
        match: dict[str, Any] = {"mode": board}
        if period == "week":
            match["week"] = current_week()
        elif period == "today":
            match["day"] = day or datetime.now(timezone.utc).date().isoformat()
        cursor = await db.scores.aggregate([
            {"$match": match},
            {"$group": {"_id": "$user_id", "value": {"$max": "$score"}}},
            {"$sort": {"value": -1, "_id": 1}},
        ])
        best = await cursor.to_list()
        names = await users_by_id([b["_id"] for b in best[:50]] + [user["_id"]])
        rows = [(b["_id"], names.get(b["_id"], {}).get("username", "?"), b["value"]) for b in best]
    entries, me_entry = [], None
    rank, last_value = 0, None
    for i, (uid, name, value) in enumerate(rows, start=1):
        if value != last_value:
            rank, last_value = i, value
        if i <= 50 or uid == user["_id"]:
            e = s.LeaderboardEntry(rank=rank, user_id=uid, username=name, value=value)
            if i <= 50:
                entries.append(e)
            if uid == user["_id"]:
                me_entry = e
    return s.LeaderboardOut(board=board, period=period, entries=entries, me=me_entry)


# ---------- leagues ----------

@app.get("/league", response_model=s.LeagueOut)
async def league(user: User = Depends(current_user)):
    db = get_db()
    week = current_week()
    await close_week_if_needed(week)
    user = await db.users.find_one({"_id": user["_id"]}) or user  # tier may have just changed
    mine = await db.league_memberships.find_one({"user_id": user["_id"], "week": week})
    members: list[s.LeagueMember] = []
    tier = user.get("tier_index", 0)
    if mine is not None:
        tier = mine["tier_index"]
        group = await db.league_memberships.find({"group_id": mine["group_id"]}).sort("xp", DESCENDING).to_list()
        names = await users_by_id([m["user_id"] for m in group])
        members = [
            s.LeagueMember(rank=i, user_id=m["user_id"], username=names.get(m["user_id"], {}).get("username", "?"), xp=m["xp"])
            for i, m in enumerate(group, start=1)
        ]
    return s.LeagueOut(tier=tier_name(tier), tier_index=tier, week=week, members=members,
                       promote=PROMOTE, demote=DEMOTE, ends_at=week_end().isoformat())


# ---------- friends ----------

async def _friend_ids(user_id: str) -> set[str]:
    return set(await get_db().friendships.distinct("friend_id", {"user_id": user_id}))


@app.get("/friends", response_model=s.FriendsOut)
async def friends(user: User = Depends(current_user)):
    db = get_db()
    ids = await _friend_ids(user["_id"])
    friend_users = await db.users.find({"_id": {"$in": list(ids)}}).sort("username_lower", 1).to_list() if ids else []
    incoming = await db.friend_requests.find({"to_id": user["_id"]}).to_list()
    outgoing = await db.friend_requests.find({"from_id": user["_id"]}).to_list()
    others = await users_by_id([r["from_id"] for r in incoming] + [r["to_id"] for r in outgoing])
    return s.FriendsOut(
        friends=[user_out(u) for u in friend_users],
        incoming=[s.FriendRequestOut(id=r["_id"], user=user_out(others[r["from_id"]])) for r in incoming if r["from_id"] in others],
        outgoing=[s.FriendRequestOut(id=r["_id"], user=user_out(others[r["to_id"]])) for r in outgoing if r["to_id"] in others],
    )


async def _make_friends(a: str, b: str) -> None:
    for x, y in ((a, b), (b, a)):
        await get_db().friendships.update_one(
            {"user_id": x, "friend_id": y}, {"$setOnInsert": {"_id": new_id()}}, upsert=True
        )


@app.post("/friends/requests", response_model=s.FriendRequestResult)
async def add_friend(body: s.UsernameIn, user: User = Depends(current_user)):
    db = get_db()
    other = await db.users.find_one({"username_lower": body.username.lower()})
    if other is None:
        raise HTTPException(404, "No player with that name")
    if other["_id"] == user["_id"]:
        raise HTTPException(400, "That's you")
    if other["_id"] in await _friend_ids(user["_id"]):
        return s.FriendRequestResult(status="already_friends")
    reverse = await db.friend_requests.find_one_and_delete({"from_id": other["_id"], "to_id": user["_id"]})
    if reverse is not None:  # they already asked: accept straight away
        await _make_friends(user["_id"], other["_id"])
        return s.FriendRequestResult(status="accepted")
    try:
        await db.friend_requests.insert_one(
            {"_id": new_id(), "from_id": user["_id"], "to_id": other["_id"], "created_at": utcnow()}
        )
    except DuplicateKeyError:
        pass  # already sent
    return s.FriendRequestResult(status="sent")


@app.post("/friends/requests/{request_id}/accept")
async def accept_friend(request_id: str, user: User = Depends(current_user)):
    r = await get_db().friend_requests.find_one_and_delete({"_id": request_id, "to_id": user["_id"]})
    if r is None:
        raise HTTPException(404, "Request not found")
    await _make_friends(r["from_id"], r["to_id"])
    return {}


@app.delete("/friends/requests/{request_id}")
async def decline_friend(request_id: str, user: User = Depends(current_user)):
    result = await get_db().friend_requests.delete_one(
        {"_id": request_id, "$or": [{"to_id": user["_id"]}, {"from_id": user["_id"]}]}
    )
    if result.deleted_count == 0:
        raise HTTPException(404, "Request not found")
    return {}


@app.delete("/friends/{friend_id}")
async def remove_friend(friend_id: str, user: User = Depends(current_user)):
    await get_db().friendships.delete_many({"$or": [
        {"user_id": user["_id"], "friend_id": friend_id},
        {"user_id": friend_id, "friend_id": user["_id"]},
    ]})
    return {}


# ---------- challenges ----------

def _iso(dt: datetime) -> str:
    return dt.replace(tzinfo=None).isoformat() + "Z"


async def _challenges_out(challenges: list[dict[str, Any]]) -> list[s.ChallengeOut]:
    users = await users_by_id([c["from_id"] for c in challenges] + [c["to_id"] for c in challenges])
    return [
        s.ChallengeOut(id=c["_id"], code=c["code"], from_=user_out(users[c["from_id"]]), to=user_out(users[c["to_id"]]),
                       created_at=_iso(c["created_at"]))
        for c in challenges if c["from_id"] in users and c["to_id"] in users
    ]


@app.post("/challenges", response_model=s.ChallengeOut, response_model_by_alias=True)
async def create_challenge(body: s.ChallengeIn, user: User = Depends(current_user)):
    if body.user_id not in await _friend_ids(user["_id"]):
        raise HTTPException(403, "You can only challenge friends")
    for _ in range(10):
        c = {"_id": new_id(), "code": new_code(), "from_id": user["_id"], "to_id": body.user_id,
             "created_at": utcnow(), "active": True}
        try:
            await get_db().challenges.insert_one(c)
            return (await _challenges_out([c]))[0]
        except DuplicateKeyError:
            continue  # code clash: pick another
    raise HTTPException(500, "Couldn't create the challenge. Try again.")


@app.get("/challenges", response_model=s.ChallengesOut, response_model_by_alias=True)
async def list_challenges(user: User = Depends(current_user)):
    db = get_db()
    open_since = {"active": True, "created_at": {"$gte": utcnow() - timedelta(minutes=settings.challenge_ttl_minutes)}}
    incoming = await db.challenges.find({**open_since, "to_id": user["_id"]}).sort("created_at", DESCENDING).to_list()
    outgoing = await db.challenges.find({**open_since, "from_id": user["_id"]}).sort("created_at", DESCENDING).to_list()
    return s.ChallengesOut(incoming=await _challenges_out(incoming), outgoing=await _challenges_out(outgoing))


@app.delete("/challenges/{challenge_id}")
async def cancel_challenge(challenge_id: str, user: User = Depends(current_user)):
    result = await get_db().challenges.update_one(
        {"_id": challenge_id, "$or": [{"from_id": user["_id"]}, {"to_id": user["_id"]}]}, {"$set": {"active": False}}
    )
    if result.matched_count == 0:
        raise HTTPException(404, "Challenge not found")
    return {}


# ---------- match history ----------

@app.get("/matches", response_model=s.MatchesOut)
async def matches(user: User = Depends(current_user)):
    me_id = user["_id"]
    rows = await get_db().matches.find({"players": me_id}).sort("ended_at", DESCENDING).limit(20).to_list()
    opponents = await users_by_id([p for m in rows for p in m["players"] if p != me_id])
    out = []
    for m in rows:
        i = m["players"].index(me_id)
        mine, theirs = m["scores"][i], m["scores"][1 - i]
        opponent = opponents.get(m["players"][1 - i])
        if m.get("forfeit_by"):
            outcome = "loss" if m["forfeit_by"] == me_id else "win"
        else:
            outcome = "win" if mine > theirs else "loss" if mine < theirs else "draw"
        out.append(s.MatchOut(id=m["_id"], opponent=opponent["username"] if opponent else "?", you=mine,
                              opponent_score=theirs, outcome=outcome, rating_change=m["changes"][i],
                              ranked=m["ranked"], ended_at=_iso(m["ended_at"])))
    return s.MatchesOut(matches=out)


# ---------- duels ----------

@app.websocket("/ws/duel")
async def duel_socket(ws: WebSocket, token: str | None = None, queue: str | None = None, room: str | None = None):
    await ws.accept()
    user = await user_for_token(token)
    if user is None:
        await ws.send_json({"type": "error", "message": "Sign in again: this profile isn't recognised"})
        await ws.close(code=4401)
        return
    p = Player(ws=ws, user_id=user["_id"], username=user["username"], rating=user.get("rating", 1000),
               tier_index=user.get("tier_index", 0))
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
