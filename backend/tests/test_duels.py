import threading

from app.game import QuestionStream, elo_update


def solve(text: str) -> int:
    a, op, b = text.split()
    a, b = int(a), int(b)
    return {"+": a + b, "−": a - b, "×": a * b, "÷": a // b}[op]


def play(client, token, query, answers_to_give, out, key, ready=None):
    with client.websocket_connect(f"/ws/duel?token={token}&{query}") as ws:
        answered = 0
        while True:
            msg = ws.receive_json()
            if msg["type"] == "room" and ready is not None:
                out["code"] = msg["code"]
                ready.set()
            if msg["type"] == "question" and answered < answers_to_give:
                ws.send_json({"type": "answer", "index": msg["index"], "value": solve(msg["text"])})
                answered += 1
            if msg["type"] == "finished":
                out[key] = msg
                return


def test_question_stream_is_deterministic_and_correct():
    a, b = QuestionStream(5, 4), QuestionStream(5, 4)
    for i in range(50):
        assert a.get(i) == b.get(i)
        assert solve(a.get(i).text) == a.get(i).answer


def test_elo():
    assert elo_update(1000, 1000, 1.0) == 1016
    assert elo_update(1000, 1000, 0.0) == 984


def test_ranked_duel_updates_ratings(client, make_user):
    a, b = make_user(), make_user()
    out = {}
    ta = threading.Thread(target=play, args=(client, a["token"], "queue=ranked", 5, out, "a"))
    tb = threading.Thread(target=play, args=(client, b["token"], "queue=ranked", 2, out, "b"))
    ta.start(); tb.start(); ta.join(15); tb.join(15)
    assert out["a"]["outcome"] == "win" and out["b"]["outcome"] == "loss"
    assert out["a"]["you"] == 5 and out["a"]["opponent"] == 2
    assert out["a"]["rating_after"] > 1000 > out["b"]["rating_after"]
    assert client.get("/me", headers=a["headers"]).json()["rating"] == out["a"]["rating_after"]
    history = client.get("/matches", headers=b["headers"]).json()["matches"]
    assert history[0]["outcome"] == "loss" and history[0]["opponent"] == a["name"] and history[0]["ranked"]


def test_room_duel_is_unrated(client, make_user):
    a, b = make_user(), make_user()
    out, ready = {}, threading.Event()
    ta = threading.Thread(target=play, args=(client, a["token"], "room=new", 1, out, "a", ready))
    ta.start()
    assert ready.wait(5)
    tb = threading.Thread(target=play, args=(client, b["token"], f"room={out['code']}", 3, out, "b"))
    tb.start(); ta.join(15); tb.join(15)
    assert out["b"]["outcome"] == "win" and out["b"]["ranked"] is False
    assert out["b"]["rating_after"] == out["b"]["rating_before"]


def test_unknown_room_and_bad_token(client, make_user):
    u = make_user()
    with client.websocket_connect(f"/ws/duel?token={u['token']}&room=ZZZZZZ") as ws:
        assert ws.receive_json()["type"] == "error"
    with client.websocket_connect("/ws/duel?token=bad&queue=ranked") as ws:
        assert ws.receive_json()["type"] == "error"


def test_challenge_code_opens_room(client, make_user):
    a, b = make_user(), make_user()
    client.post("/friends/requests", json={"username": b["name"]}, headers=a["headers"])
    client.post("/friends/requests", json={"username": a["name"]}, headers=b["headers"])
    code = client.post("/challenges", json={"user_id": b["id"]}, headers=a["headers"]).json()["code"]
    out, ready = {}, threading.Event()
    ta = threading.Thread(target=play, args=(client, a["token"], f"room={code}", 2, out, "a", ready))
    ta.start()
    assert ready.wait(5)
    tb = threading.Thread(target=play, args=(client, b["token"], f"room={code}", 2, out, "b"))
    tb.start(); ta.join(15); tb.join(15)
    assert out["a"]["outcome"] == "draw" == out["b"]["outcome"]
    assert client.get("/challenges", headers=b["headers"]).json()["incoming"] == []
