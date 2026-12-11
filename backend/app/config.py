import os


class Settings:
    mongodb_url: str = os.getenv("MGQ_MONGODB_URL", "mongodb://localhost:27017")
    mongodb_db: str = os.getenv("MGQ_MONGODB_DB", "mathgamequizz")
    duel_duration_ms: int = int(os.getenv("MGQ_DUEL_DURATION_MS", "60000"))
    duel_countdown_ms: int = int(os.getenv("MGQ_DUEL_COUNTDOWN_MS", "3000"))
    # OAuth client IDs whose Google ID tokens are accepted, comma-separated. The Android app asks
    # Google for a token addressed to the *web* client ID, so that one must be listed here.
    google_client_ids: list[str] = [c.strip() for c in os.getenv("MGQ_GOOGLE_CLIENT_IDS", "").split(",") if c.strip()]
    challenge_ttl_minutes: int = int(os.getenv("MGQ_CHALLENGE_TTL_MINUTES", "15"))


settings = Settings()
