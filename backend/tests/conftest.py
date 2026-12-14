import os
import sys
import uuid
from pathlib import Path

os.environ["MGQ_DUEL_DURATION_MS"] = "1500"
os.environ["MGQ_DUEL_COUNTDOWN_MS"] = "100"
os.environ["MGQ_GOOGLE_CLIENT_IDS"] = "test-web-client.apps.googleusercontent.com"
REAL_MONGO = os.getenv("MGQ_TEST_MONGODB_URL")
if REAL_MONGO:
    os.environ["MGQ_MONGODB_URL"] = REAL_MONGO
    os.environ["MGQ_MONGODB_DB"] = f"mgq_test_{uuid.uuid4().hex[:8]}"
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import pytest  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

from app import db as app_db  # noqa: E402
from app.main import app  # noqa: E402


@pytest.fixture(scope="session")
def client():
    if not REAL_MONGO:
        from async_mongomock import AsyncDatabase

        app_db.use_database(AsyncDatabase())
    with TestClient(app) as c:
        yield c
        if REAL_MONGO:
            c.portal.call(app_db._client.drop_database, os.environ["MGQ_MONGODB_DB"])


_counter = iter(range(10_000))


@pytest.fixture
def make_user(client):
    def make(name: str | None = None):
        name = name or f"user{next(_counter)}_{os.getpid() % 1000}"
        r = client.post("/auth/guest", json={"username": name})
        assert r.status_code == 200, r.text
        data = r.json()
        return {"token": data["token"], "id": data["user"]["id"], "name": name,
                "headers": {"Authorization": f"Bearer {data['token']}"}}
    return make
