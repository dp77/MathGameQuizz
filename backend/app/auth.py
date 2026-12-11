from __future__ import annotations

import hashlib
import secrets
from typing import Any

from fastapi import Header, HTTPException

from .db import get_db


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def new_token() -> str:
    return secrets.token_urlsafe(32)


async def user_for_token(token: str | None) -> dict[str, Any] | None:
    if not token:
        return None
    return await get_db().users.find_one({"token_hashes": hash_token(token)})


async def current_user(authorization: str | None = Header(default=None)) -> dict[str, Any]:
    token = authorization.removeprefix("Bearer ").strip() if authorization else None
    user = await user_for_token(token)
    if user is None:
        raise HTTPException(status_code=401, detail="Sign in again: this profile isn't recognised")
    return user
