# MathGameQuizz backend

FastAPI server for the online parts of the app: guest profiles, score submission,
leaderboards, weekly leagues, friends, duel challenges and live 1v1 duels over WebSocket.

## Run it locally

```bash
cd backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

The Android emulator reaches your computer at `http://10.0.2.2:8000`, which is the app's
default server address. For a phone on the same Wi-Fi, or a real server, build the app with
another address:

```bash
./gradlew assembleDebug -Pmgq.apiBaseUrl=https://your-server.example.com
```

Plain `http` is allowed only for `10.0.2.2` and `localhost` (see
`app/src/main/res/xml/network_security_config.xml`), so a real server needs `https`.

Interactive API docs are at `http://localhost:8000/docs` while the server runs.

## Tests

```bash
pip install -r requirements-dev.txt
pytest
```

## Settings

| Variable | Default | Meaning |
| --- | --- | --- |
| `MGQ_DATABASE_URL` | `sqlite:///./mathgamequizz.db` | Any SQLAlchemy URL, for example PostgreSQL in production |
| `MGQ_DUEL_DURATION_MS` | `60000` | Length of a duel |
| `MGQ_DUEL_COUNTDOWN_MS` | `3000` | Countdown before a duel starts |
| `MGQ_CHALLENGE_TTL_MINUTES` | `15` | How long a friend's duel challenge stays open |

## Things to know before going live

- **Run one worker.** Matchmaking and running duels live in the server's memory, so two
  workers would split players between them. To scale out, move the duel hub to Redis
  or a similar shared store.
- **Guest profiles only.** A profile is a random token stored on the phone. Uninstalling
  the app loses it. Linking Google sign-in or email is the natural next step.
- **Scores are checked, not proven.** The server rejects impossible scores (too many answers
  per second, scores that don't match the answer count), but a determined player could still
  send fake ones. Duels are safer because the server creates and checks every question.
- **Leagues** close each Monday at 00:00 UTC. The top 5 of a group move up a tier and the
  bottom 5 move down, when the group has at least 10 players.

## API summary

| Method | Path | What it does |
| --- | --- | --- |
| POST | `/auth/guest` | Create a guest profile, returns a token |
| GET, PATCH | `/me` | Read the profile or change the name |
| POST | `/scores` | Submit a Sprint, Daily, Grid or Recall result; adds league XP |
| GET | `/leaderboard?board=&period=` | Boards: `sprint`, `daily`, `grid`, `recall`, `rating`; periods: `today`, `week`, `all` |
| GET | `/league` | Your weekly league group |
| GET | `/friends` | Friends and pending requests |
| POST | `/friends/requests` | Send a request by player name |
| POST | `/friends/requests/{id}/accept` | Accept a request |
| DELETE | `/friends/requests/{id}` | Decline or cancel a request |
| DELETE | `/friends/{user_id}` | Remove a friend |
| POST, GET | `/challenges` | Challenge a friend to a duel, or list open challenges |
| DELETE | `/challenges/{id}` | Cancel a challenge |
| GET | `/matches` | Your recent online duels |
| WS | `/ws/duel?token=&queue=ranked` | Ranked matchmaking |
| WS | `/ws/duel?token=&room=new` or `&room=CODE` | Private room for friends |

Send the token as `Authorization: Bearer <token>` on REST calls.

### Duel messages

Server to app: `waiting`, `room {code}`, `matched {opponent, duration_ms, starts_in_ms, ranked}`,
`question {index, text, answer_length}`, `answer_result {index, correct}`,
`progress {you, opponent}`, `finished {you, opponent, outcome, rating_before, rating_after, ranked}`,
`opponent_left`, `error {message}`.

App to server: `answer {index, value}` and `skip {index}`.

Both players get the same questions in the same order. A wrong answer keeps the same question.
The player with more correct answers when time runs out wins. Ranked duels update Elo ratings
(K = 32); room duels don't.
