from datetime import date


def test_guest_and_rename(client, make_user):
    u = make_user()
    r = client.get("/me", headers=u["headers"])
    assert r.json()["username"] == u["name"]
    assert r.json()["rating"] == 1000 and r.json()["tier"] == "Bronze"
    r = client.patch("/me", json={"username": u["name"] + "x"}, headers=u["headers"])
    assert r.status_code == 200 and r.json()["username"] == u["name"] + "x"


def test_generated_name_and_duplicates(client, make_user):
    r = client.post("/auth/guest", json={})
    assert r.status_code == 200 and r.json()["user"]["username"].startswith("player")
    u = make_user()
    assert client.post("/auth/guest", json={"username": u["name"].upper()}).status_code == 409
    assert client.post("/auth/guest", json={"username": "no spaces!"}).status_code == 422


def test_bad_token(client):
    assert client.get("/me", headers={"Authorization": "Bearer nope"}).status_code == 401


def test_scores_leaderboard_and_xp(client, make_user):
    a, b = make_user(), make_user()
    ok = client.post("/scores", json={"mode": "sprint", "score": 300, "correct": 20, "wrong": 2, "duration_ms": 60000},
                     headers=a["headers"])
    assert ok.json() == {"accepted": True, "xp": 15}
    client.post("/scores", json={"mode": "sprint", "score": 500, "correct": 30, "wrong": 0, "duration_ms": 60000},
                headers=b["headers"])
    # Impossible run: 400 answers in a minute.
    bad = client.post("/scores", json={"mode": "sprint", "score": 9000, "correct": 400, "wrong": 0, "duration_ms": 60000},
                      headers=a["headers"])
    assert bad.json()["accepted"] is False
    board = client.get("/leaderboard", params={"board": "sprint", "period": "week"}, headers=a["headers"]).json()
    names = [e["username"] for e in board["entries"]]
    assert names.index(b["name"]) < names.index(a["name"])
    assert board["me"]["username"] == a["name"]


def test_daily_counts_once_per_day(client, make_user):
    u = make_user()
    day = date.today().isoformat()
    body = {"mode": "daily", "score": 800, "correct": 25, "wrong": 1, "duration_ms": 0, "day": day}
    assert client.post("/scores", json=body, headers=u["headers"]).json()["accepted"] is True
    assert client.post("/scores", json=body, headers=u["headers"]).json()["accepted"] is False
    board = client.get("/leaderboard", params={"board": "daily", "period": "today", "day": day}, headers=u["headers"]).json()
    assert any(e["username"] == u["name"] and e["value"] == 800 for e in board["entries"])


def test_league_shows_group(client, make_user):
    u = make_user()
    client.post("/scores", json={"mode": "grid", "score": 200, "correct": 1, "wrong": 0, "duration_ms": 50000},
                headers=u["headers"])
    league = client.get("/league", headers=u["headers"]).json()
    assert league["tier"] == "Bronze"
    assert any(m["username"] == u["name"] and m["xp"] == 10 for m in league["members"])


def test_friends_and_challenges(client, make_user):
    a, b = make_user(), make_user()
    assert client.post("/friends/requests", json={"username": b["name"]}, headers=a["headers"]).json()["status"] == "sent"
    incoming = client.get("/friends", headers=b["headers"]).json()["incoming"]
    assert incoming[0]["user"]["username"] == a["name"]
    assert client.post(f"/friends/requests/{incoming[0]['id']}/accept", headers=b["headers"]).status_code == 200
    assert [f["username"] for f in client.get("/friends", headers=a["headers"]).json()["friends"]] == [b["name"]]

    ch = client.post("/challenges", json={"user_id": b["id"]}, headers=a["headers"])
    assert ch.status_code == 200 and len(ch.json()["code"]) == 6 and ch.json()["from"]["username"] == a["name"]
    assert client.get("/challenges", headers=b["headers"]).json()["incoming"][0]["code"] == ch.json()["code"]

    stranger = make_user()
    assert client.post("/challenges", json={"user_id": stranger["id"]}, headers=a["headers"]).status_code == 403
    client.delete(f"/friends/{b['id']}", headers=a["headers"])
    assert client.get("/friends", headers=b["headers"]).json()["friends"] == []


def test_mutual_request_accepts(client, make_user):
    a, b = make_user(), make_user()
    client.post("/friends/requests", json={"username": b["name"]}, headers=a["headers"])
    r = client.post("/friends/requests", json={"username": a["name"]}, headers=b["headers"])
    assert r.json()["status"] == "accepted"
