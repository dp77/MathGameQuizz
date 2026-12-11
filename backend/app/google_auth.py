"""Checks Google ID tokens sent by the app after Sign in with Google."""
from __future__ import annotations

from dataclasses import dataclass

from fastapi import HTTPException
from starlette.concurrency import run_in_threadpool

from .config import settings

GOOGLE_ISSUERS = {"accounts.google.com", "https://accounts.google.com"}


@dataclass
class GoogleIdentity:
    sub: str
    email: str | None
    name: str | None


def _verify_sync(token: str) -> dict:
    from google.auth.transport import requests as google_requests
    from google.oauth2 import id_token

    # Checks the signature against Google's public keys, the expiry and the audience.
    return id_token.verify_oauth2_token(token, google_requests.Request(), audience=settings.google_client_ids)


async def verify(token: str) -> GoogleIdentity:
    if not settings.google_client_ids:
        raise HTTPException(503, "Google sign-in isn't set up on this server")
    from google.auth.exceptions import TransportError

    try:
        claims = await run_in_threadpool(_verify_sync, token)
    except TransportError:
        raise HTTPException(503, "Couldn't reach Google to check the sign-in. Try again.")
    except Exception:
        raise HTTPException(401, "Google sign-in failed. Try again.")
    if claims.get("iss") not in GOOGLE_ISSUERS:
        raise HTTPException(401, "Google sign-in failed. Try again.")
    email = claims.get("email") if claims.get("email_verified") else None
    return GoogleIdentity(sub=str(claims["sub"]), email=email, name=claims.get("name") or claims.get("given_name"))
