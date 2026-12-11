package com.math.game.quizz.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class UserDto(
    val id: String,
    val username: String,
    val rating: Int = 1000,
    val tier: String = "Bronze",
    @SerialName("google_linked") val googleLinked: Boolean = false,
)

@Serializable
data class GoogleRequest(@SerialName("id_token") val idToken: String)

@Serializable
data class GuestRequest(val username: String? = null)

@Serializable
data class AuthResponse(val token: String, val user: UserDto)

@Serializable
data class UsernameRequest(val username: String)

@Serializable
data class ScoreRequest(
    val mode: String,
    val score: Int,
    val correct: Int,
    val wrong: Int,
    @SerialName("duration_ms") val durationMs: Long,
    val day: String? = null,
)

@Serializable
data class ScoreResponse(val accepted: Boolean, val xp: Int = 0)

@Serializable
data class LeaderboardEntry(
    val rank: Int,
    @SerialName("user_id") val userId: String,
    val username: String,
    val value: Int,
)

@Serializable
data class LeaderboardResponse(
    val board: String,
    val period: String,
    val entries: List<LeaderboardEntry>,
    val me: LeaderboardEntry? = null,
)

@Serializable
data class LeagueMember(
    val rank: Int,
    @SerialName("user_id") val userId: String,
    val username: String,
    val xp: Int,
)

@Serializable
data class LeagueResponse(
    val tier: String,
    @SerialName("tier_index") val tierIndex: Int,
    val week: String,
    val members: List<LeagueMember>,
    val promote: Int,
    val demote: Int,
    @SerialName("ends_at") val endsAt: String,
)

@Serializable
data class FriendRequestDto(val id: String, val user: UserDto)

@Serializable
data class FriendsResponse(
    val friends: List<UserDto>,
    val incoming: List<FriendRequestDto>,
    val outgoing: List<FriendRequestDto>,
)

@Serializable
data class FriendRequestResult(val status: String)

@Serializable
data class ChallengeRequest(@SerialName("user_id") val userId: String)

@Serializable
data class ChallengeDto(
    val id: String,
    val code: String,
    val from: UserDto,
    val to: UserDto,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class ChallengesResponse(val incoming: List<ChallengeDto>, val outgoing: List<ChallengeDto>)

@Serializable
data class MatchDto(
    val id: String,
    val opponent: String,
    val you: Int,
    @SerialName("opponent_score") val opponentScore: Int,
    val outcome: String,
    @SerialName("rating_change") val ratingChange: Int,
    val ranked: Boolean,
    @SerialName("ended_at") val endedAt: String,
)

@Serializable
data class MatchesResponse(val matches: List<MatchDto>)

@Serializable
data class ErrorResponse(val detail: String? = null)
