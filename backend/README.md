# MathGameQuizz backend

FastAPI server for the online parts of the app: guest and Google profiles, score submission,
leaderboards, weekly leagues, friends, duel challenges and live 1v1 duels over WebSocket.
Data is stored in MongoDB through PyMongo's async driver.

## Run it locally

You need a MongoDB server. Locally, either install MongoDB Community Server, or with Docker:

```bash
docker run -d --name mgq-mongo -p 27017:27017 mongo:8
```

Then:

```bash
cd backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
export MGQ_MONGODB_URL="mongodb://localhost:27017"          # or your MongoDB Atlas connection string
export MGQ_GOOGLE_CLIENT_IDS="1234-abc.apps.googleusercontent.com"   # your Web client ID, for Google sign-in
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

Indexes are created when the server starts.

The app's default server address is the test server, `http://94.136.185.237:8228`. To use a
server on your computer from the Android emulator (`http://10.0.2.2:8000`), a phone on the same
Wi-Fi, or another server, build the app with another address:

```bash
./gradlew assembleDebug -Pmgq.apiBaseUrl=http://10.0.2.2:8000
```

Plain `http` is allowed only for `10.0.2.2`, `localhost` and, temporarily, the test server
`94.136.185.237` (see `app/src/main/res/xml/network_security_config.xml`). Remove the test
server from that file once it has `https`; any other real server needs `https`.

Interactive API docs are at `http://localhost:8000/docs` while the server runs.

## Tests

```bash
pip install -r requirements-dev.txt
pytest
```

By default the tests use an in-memory stand-in for MongoDB (mongomock), so no server is needed.
To run them against a real server, set `MGQ_TEST_MONGODB_URL=mongodb://localhost:27017`; they use
a temporary database and drop it afterwards.

## Settings

| Variable | Default | Meaning |
| --- | --- | --- |
| `MGQ_MONGODB_URL` | `mongodb://localhost:27017` | MongoDB connection string, for example MongoDB Atlas |
| `MGQ_MONGODB_DB` | `mathgamequizz` | Database name |
| `MGQ_GOOGLE_CLIENT_IDS` | empty | Comma-separated OAuth client IDs accepted for Google sign-in. Put the **Web** client ID here. Empty turns Google sign-in off |
| `MGQ_DUEL_DURATION_MS` | `60000` | Length of a duel |
| `MGQ_DUEL_COUNTDOWN_MS` | `3000` | Countdown before a duel starts |
| `MGQ_CHALLENGE_TTL_MINUTES` | `15` | How long a friend's duel challenge stays open |

## Things to know before going live

- **Run one worker.** Matchmaking and running duels live in the server's memory, so two
  workers would split players between them. To scale out, move the duel hub to Redis
  or a similar shared store.
- **Profiles.** A guest profile is a random token stored on the phone, so uninstalling the app
  loses it unless the player linked Google. Signing in with Google on a new phone reaches the
  same profile. Each signed-in phone gets its own token; `POST /auth/logout` removes one.
- **Scores are checked, not proven.** The server rejects impossible scores (too many answers
  per second, scores that don't match the answer count), but a determined player could still
  send fake ones. Duels are safer because the server creates and checks every question.
- **Leagues** close each Monday at 00:00 UTC. The top 5 of a group move up a tier and the
  bottom 5 move down, when the group has at least 10 players.

## API summary

| Method | Path | What it does |
| --- | --- | --- |
| POST | `/auth/guest` | Create a guest profile, returns a token |
| POST | `/auth/google` | Body `{id_token}`. Signs in with Google, creating a profile the first time. Sent with a guest's token, it links Google to that profile instead |
| POST | `/auth/logout` | Forget this phone's token |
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

## Setting up Google sign-in

The app uses Android Credential Manager (no Firebase). In Google Cloud Console, under
APIs & Services > Credentials, for one project:

1. Set up the OAuth consent screen (app name, support email).
2. Create an OAuth client of type **Web application**. Its client ID goes in both places:
   the backend's `MGQ_GOOGLE_CLIENT_IDS` and the app's `mgq.googleWebClientId` Gradle property.
3. Create an OAuth client of type **Android** with package name `com.math.game.quizz` and the
   SHA-1 of your signing key (`./gradlew signingReport` shows the debug one). Make one for the
   debug key and one for the release key; if you publish through Google Play, also add Play's
   app signing SHA-1. The app never uses this ID directly, but Google refuses sign-in without it.
