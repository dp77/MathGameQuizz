import os
import sys
import tempfile
from pathlib import Path

_tmp = tempfile.mkdtemp()
os.environ["MGQ_DATABASE_URL"] = f"sqlite:///{_tmp}/test.db"
os.environ["MGQ_DUEL_DURATION_MS"] = "1500"
os.environ["MGQ_DUEL_COUNTDOWN_MS"] = "100"
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import pytest  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

from app.main import app  # noqa: E402


@pytest.fixture(scope="session")
def client():
    with TestClient(app) as c:
        yield c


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
