from __future__ import annotations

from pydantic import BaseModel, Field

USERNAME_PATTERN = r"^[A-Za-z0-9_]{3,20}$"


class UserOut(BaseModel):
    id: str
    username: str
    rating: int
    tier: str
    google_linked: bool = False


class GuestIn(BaseModel):
    username: str | None = Field(default=None, pattern=USERNAME_PATTERN)


class GoogleIn(BaseModel):
    id_token: str = Field(min_length=20)


class AuthOut(BaseModel):
    token: str
    user: UserOut


class UsernameIn(BaseModel):
    username: str = Field(pattern=USERNAME_PATTERN)


class ScoreIn(BaseModel):
    mode: str
    score: int = Field(ge=0)
    correct: int = Field(ge=0)
    wrong: int = Field(ge=0)
    duration_ms: int = Field(ge=0)
    day: str | None = Field(default=None, pattern=r"^\d{4}-\d{2}-\d{2}$")


class ScoreOut(BaseModel):
    accepted: bool
    xp: int = 0


class LeaderboardEntry(BaseModel):
    rank: int
    user_id: str
    username: str
    value: int


class LeaderboardOut(BaseModel):
    board: str
    period: str
    entries: list[LeaderboardEntry]
    me: LeaderboardEntry | None = None


class LeagueMember(BaseModel):
    rank: int
    user_id: str
    username: str
    xp: int


class LeagueOut(BaseModel):
    tier: str
    tier_index: int
    week: str
    members: list[LeagueMember]
    promote: int
    demote: int
    ends_at: str


class FriendRequestOut(BaseModel):
    id: str
    user: UserOut


class FriendsOut(BaseModel):
    friends: list[UserOut]
    incoming: list[FriendRequestOut]
    outgoing: list[FriendRequestOut]


class FriendRequestResult(BaseModel):
    status: str


class ChallengeIn(BaseModel):
    user_id: str


class ChallengeOut(BaseModel):
    id: str
    code: str
    from_: UserOut = Field(serialization_alias="from")
    to: UserOut
    created_at: str


class ChallengesOut(BaseModel):
    incoming: list[ChallengeOut]
    outgoing: list[ChallengeOut]


class MatchOut(BaseModel):
    id: str
    opponent: str
    you: int
    opponent_score: int
    outcome: str
    rating_change: int
    ranked: bool
    ended_at: str


class MatchesOut(BaseModel):
    matches: list[MatchOut]
