import pytest

from app import google_auth

AUD = "test-web-client.apps.googleusercontent.com"


@pytest.fixture
def fake_google(monkeypatch):
    """Replaces Google's signature check: a token "good-<sub>-<name>" stands for that Google account."""
    def verify(token: str) -> dict:
        if not token.startswith("good-"):
            raise ValueError("bad token")
        _, sub, name = token.split("-", 2)
        return {"iss": "https://accounts.google.com", "aud": AUD, "sub": sub, "name": name,
                "email": f"{name}@example.com", "email_verified": True}
    monkeypatch.setattr(google_auth, "_verify_sync", verify)


def sign_in(client, token, headers=None):
    return client.post("/auth/google", json={"id_token": token + "x" * 20}, headers=headers or {})


def test_new_google_user_then_same_account_again(client, fake_google):
    first = sign_in(client, "good-1001-Asha Rao")
    assert first.status_code == 200, first.text
    user = first.json()["user"]
    assert user["google_linked"] is True and user["username"].startswith("Asha_Rao")
    second = sign_in(client, "good-1001-Asha Rao")
    assert second.json()["user"]["id"] == user["id"]
    # Both devices stay signed in.
    for t in (first.json()["token"], second.json()["token"]):
        assert client.get("/me", headers={"Authorization": f"Bearer {t}"}).status_code == 200


def test_guest_links_google_and_keeps_profile(client, make_user, fake_google):
    g = make_user()
    r = sign_in(client, "good-2002-Ravi", headers=g["headers"])
    assert r.status_code == 200 and r.json()["user"]["id"] == g["id"] and r.json()["user"]["google_linked"]
    # Signing in with Google on another phone reaches the same profile.
    assert sign_in(client, "good-2002-Ravi").json()["user"]["id"] == g["id"]


def test_google_account_already_used_elsewhere(client, make_user, fake_google):
    sign_in(client, "good-3003-Meera")
    other_guest = make_user()
    r = sign_in(client, "good-3003-Meera", headers=other_guest["headers"])
    assert r.status_code == 409


def test_bad_google_token(client, fake_google):
    assert sign_in(client, "forged").status_code == 401


def test_logout_removes_only_that_token(client, fake_google):
    a = sign_in(client, "good-4004-Neel").json()["token"]
    b = sign_in(client, "good-4004-Neel").json()["token"]
    assert client.post("/auth/logout", headers={"Authorization": f"Bearer {a}"}).status_code == 200
    assert client.get("/me", headers={"Authorization": f"Bearer {a}"}).status_code == 401
    assert client.get("/me", headers={"Authorization": f"Bearer {b}"}).status_code == 200
