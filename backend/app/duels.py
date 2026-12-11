"""Real-time duels over WebSocket.

The server owns the match: it picks the questions, checks every answer, keeps the clock and decides
the winner, so a modified app can't report a fake result. State lives in memory, so run a single
worker process (see README); a multi-process setup would need a shared store such as Redis.
"""
from __future__ import annotations

import asyncio
import random
import secrets
import string
import time
from dataclasses import dataclass, field

from fastapi import WebSocket
from starlette.concurrency import run_in_threadpool

from . import game
from .config import settings
from .db import Challenge, Match, SessionLocal, User, utcnow
from .leagues import add_xp
from .schemas import UserOut
from .leagues import tier_name


@dataclass
class Player:
    ws: WebSocket
    user_id: str
    username: str
    rating: int
    tier_index: int
    joined_at: float = field(default_factory=time.monotonic)
    index: int = 0
    score: int = 0
    match: "DuelMatch | None" = None
    done: asyncio.Event = field(default_factory=asyncio.Event)

    def public(self) -> dict:
        return UserOut(id=self.user_id, username=self.username, rating=self.rating,
                       tier=tier_name(self.tier_index)).model_dump()

    async def send(self, payload: dict) -> None:
        try:
            await self.ws.send_json(payload)
        except Exception:
            pass


class DuelMatch:
    def __init__(self, a: Player, b: Player, ranked: bool):
        self.players = [a, b]
        self.ranked = ranked
        self.stream = game.QuestionStream(random.randrange(1 << 30), game.level_for((a.rating + b.rating) // 2))
        self.running = False
        self.finished = False
        self.ends_at = 0.0
        self._timer: asyncio.Task | None = None
        for p in self.players:
            p.match = self

    def other(self, p: Player) -> Player:
        return self.players[1] if p is self.players[0] else self.players[0]

    async def start(self) -> None:
        for p in self.players:
            await p.send({"type": "matched", "opponent": self.other(p).public(), "ranked": self.ranked,
                          "duration_ms": settings.duel_duration_ms, "starts_in_ms": settings.duel_countdown_ms})
        self._timer = asyncio.create_task(self._run())

    async def _run(self) -> None:
        await asyncio.sleep(settings.duel_countdown_ms / 1000)
        if self.finished:
            return
        self.running = True
        self.ends_at = time.monotonic() + settings.duel_duration_ms / 1000
        for p in self.players:
            await self._send_question(p)
        await asyncio.sleep(settings.duel_duration_ms / 1000)
        await self.finish()

    async def _send_question(self, p: Player) -> None:
        q = self.stream.get(p.index)
        await p.send({"type": "question", "index": p.index, "text": q.text, "answer_length": q.answer_length})

    async def on_message(self, p: Player, msg: dict) -> None:
        if not self.running or self.finished or time.monotonic() > self.ends_at:
            return
        kind = msg.get("type")
        index = msg.get("index")
        if index != p.index:
            return  # stale message for a question the player already left
        if kind == "answer":
            value = msg.get("value")
            correct = isinstance(value, int) and value == self.stream.get(p.index).answer
            await p.send({"type": "answer_result", "index": p.index, "correct": correct})
            if correct:
                p.score += 1
                p.index += 1
                await self._send_question(p)
                for x in self.players:
                    await x.send({"type": "progress", "you": x.score, "opponent": self.other(x).score})
        elif kind == "skip":
            p.index += 1
            await self._send_question(p)

    async def on_leave(self, p: Player) -> None:
        if self.finished:
            return
        other = self.other(p)
        await other.send({"type": "opponent_left"})
        await self.finish(forfeit_by=p)

    async def finish(self, forfeit_by: Player | None = None) -> None:
        if self.finished:
            return
        self.finished = True
        self.running = False
        if self._timer and asyncio.current_task() is not self._timer:
            self._timer.cancel()
        a, b = self.players
        if forfeit_by is not None:
            score_a = 0.0 if forfeit_by is a else 1.0
        else:
            score_a = 1.0 if a.score > b.score else 0.0 if a.score < b.score else 0.5
        new_a, new_b = a.rating, b.rating
        if self.ranked:
            new_a = game.elo_update(a.rating, b.rating, score_a)
            new_b = game.elo_update(b.rating, a.rating, 1.0 - score_a)
        await run_in_threadpool(self._save, score_a, new_a, new_b, forfeit_by)
        for p, s, before, after in ((a, score_a, a.rating, new_a), (b, 1.0 - score_a, b.rating, new_b)):
            outcome = "win" if s == 1.0 else "loss" if s == 0.0 else "draw"
            await p.send({"type": "finished", "you": p.score, "opponent": self.other(p).score, "outcome": outcome,
                          "rating_before": before, "rating_after": after, "ranked": self.ranked})
            p.rating = after
            p.done.set()

    def _save(self, score_a: float, new_a: int, new_b: int, forfeit_by: Player | None) -> None:
        a, b = self.players
        with SessionLocal() as db:
            ua, ub = db.get(User, a.user_id), db.get(User, b.user_id)
            if ua is None or ub is None:
                return
            if self.ranked:
                ua.rating, ub.rating = new_a, new_b
            db.add(Match(player1_id=a.user_id, player2_id=b.user_id, score1=a.score, score2=b.score,
                         change1=new_a - a.rating, change2=new_b - b.rating, ranked=self.ranked,
                         forfeit_by=forfeit_by.user_id if forfeit_by else None, ended_at=utcnow()))
            for user, s in ((ua, score_a), (ub, 1.0 - score_a)):
                add_xp(db, user, 30 if s == 1.0 else 20 if s == 0.5 else 10)
            db.commit()


def _new_code() -> str:
    alphabet = string.ascii_uppercase.replace("O", "").replace("I", "") + "23456789"
    return "".join(secrets.choice(alphabet) for _ in range(6))


class DuelHub:
    def __init__(self) -> None:
        self.queue: list[Player] = []
        self.rooms: dict[str, Player] = {}
        self._lock = asyncio.Lock()

    @staticmethod
    def _window(p: Player, now: float) -> float:
        """Rating gap a waiting player accepts; it widens the longer they wait."""
        return 150 + (now - p.joined_at) * 25

    async def join_queue(self, p: Player) -> None:
        async with self._lock:
            self.queue.append(p)
        await p.send({"type": "waiting"})
        await self.try_match()

    async def try_match(self) -> None:
        async with self._lock:
            now = time.monotonic()
            pairs: list[tuple[Player, Player]] = []
            waiting = sorted(self.queue, key=lambda x: x.joined_at)
            used: set[int] = set()
            for i, p in enumerate(waiting):
                if id(p) in used:
                    continue
                best, best_gap = None, None
                for q in waiting[i + 1:]:
                    if id(q) in used or q.user_id == p.user_id:
                        continue
                    gap = abs(p.rating - q.rating)
                    if gap <= max(self._window(p, now), self._window(q, now)) and (best_gap is None or gap < best_gap):
                        best, best_gap = q, gap
                if best is not None:
                    used.update({id(p), id(best)})
                    pairs.append((p, best))
            self.queue = [p for p in self.queue if id(p) not in used]
        for a, b in pairs:
            await DuelMatch(a, b, ranked=True).start()

    async def open_room(self, p: Player, code: str | None) -> bool:
        """Creates a room (code None) or joins one. Returns False if the code is unknown."""
        async with self._lock:
            if code is None:
                code = _new_code()
                while code in self.rooms:
                    code = _new_code()
                self.rooms[code] = p
                host = None
            elif code in self.rooms:
                host = self.rooms[code]
                if host.user_id == p.user_id:
                    return False
                del self.rooms[code]
            elif await run_in_threadpool(_challenge_allows, code, p.user_id):
                self.rooms[code] = p  # first player of a friend challenge waits here
                host = None
            else:
                return False
        if host is None:
            await p.send({"type": "room", "code": code})
            await p.send({"type": "waiting"})
        else:
            await DuelMatch(host, p, ranked=False).start()
            await run_in_threadpool(_close_challenge, code)
        return True

    async def leave(self, p: Player) -> None:
        async with self._lock:
            self.queue = [x for x in self.queue if x is not p]
            for code, host in list(self.rooms.items()):
                if host is p:
                    del self.rooms[code]
        if p.match is not None:
            await p.match.on_leave(p)

    async def matchmaker_loop(self) -> None:
        while True:
            await asyncio.sleep(1)
            if len(self.queue) >= 2:
                await self.try_match()


def _challenge_allows(code: str, user_id: str) -> bool:
    from datetime import timedelta
    from sqlalchemy import select

    with SessionLocal() as db:
        c = db.scalar(select(Challenge).where(Challenge.code == code, Challenge.active.is_(True)))
        if c is None or user_id not in (c.from_id, c.to_id):
            return False
        return utcnow() - c.created_at <= timedelta(minutes=settings.challenge_ttl_minutes)


def _close_challenge(code: str) -> None:
    from sqlalchemy import select

    with SessionLocal() as db:
        c = db.scalar(select(Challenge).where(Challenge.code == code))
        if c is not None:
            c.active = False
            db.commit()


hub = DuelHub()
