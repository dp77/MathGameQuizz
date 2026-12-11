import os


class Settings:
    database_url: str = os.getenv("MGQ_DATABASE_URL", "sqlite:///./mathgamequizz.db")
    duel_duration_ms: int = int(os.getenv("MGQ_DUEL_DURATION_MS", "60000"))
    duel_countdown_ms: int = int(os.getenv("MGQ_DUEL_COUNTDOWN_MS", "3000"))
    challenge_ttl_minutes: int = int(os.getenv("MGQ_CHALLENGE_TTL_MINUTES", "15"))


settings = Settings()
