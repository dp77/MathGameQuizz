package com.math.game.quizz.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : IOException(message)

/** Thin client for the MathGameQuizz FastAPI backend (see /backend in the repo). */
class ApiClient(
    val baseUrl: String,
    private val tokenProvider: suspend () -> String?,
) {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json".toMediaType()

    suspend fun guest(username: String?): AuthResponse = post("/auth/guest", GuestRequest(username), auth = false)
    /** Signs in with a Google ID token; with [link] the current guest profile is linked to Google instead. */
    suspend fun google(idToken: String, link: Boolean): AuthResponse = post("/auth/google", GoogleRequest(idToken), auth = link)
    suspend fun logout(): Unit = sendUnit("POST", "/auth/logout")
    suspend fun me(): UserDto = get("/me")
    suspend fun rename(username: String): UserDto = send("PATCH", "/me", UsernameRequest(username))
    suspend fun submitScore(req: ScoreRequest): ScoreResponse = post("/scores", req)

    suspend fun leaderboard(board: String, period: String): LeaderboardResponse =
        get("/leaderboard", mapOf("board" to board, "period" to period))

    suspend fun league(): LeagueResponse = get("/league")
    suspend fun friends(): FriendsResponse = get("/friends")
    suspend fun addFriend(username: String): FriendRequestResult = post("/friends/requests", UsernameRequest(username))
    suspend fun acceptFriend(requestId: String): Unit = sendUnit("POST", "/friends/requests/$requestId/accept")
    suspend fun declineFriend(requestId: String): Unit = sendUnit("DELETE", "/friends/requests/$requestId")
    suspend fun removeFriend(userId: String): Unit = sendUnit("DELETE", "/friends/$userId")
    suspend fun challenge(userId: String): ChallengeDto = post("/challenges", ChallengeRequest(userId))
    suspend fun challenges(): ChallengesResponse = get("/challenges")
    suspend fun cancelChallenge(id: String): Unit = sendUnit("DELETE", "/challenges/$id")
    suspend fun matches(): MatchesResponse = get("/matches")

    /** ws:// or wss:// address of the duel socket. */
    fun duelSocketUrl(token: String, queue: String? = null, room: String? = null): String {
        val url = "$baseUrl/ws/duel".toHttpUrl().newBuilder()
            .addQueryParameter("token", token)
            .apply { queue?.let { addQueryParameter("queue", it) } }
            .apply { room?.let { addQueryParameter("room", it) } }
            .build().toString()
        return url.replaceFirst("http", "ws") // http->ws, https->wss
    }

    private suspend inline fun <reified T> get(path: String, query: Map<String, String> = emptyMap()): T {
        val url = (baseUrl + path).toHttpUrl().newBuilder()
            .apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()
        return execute(Request.Builder().url(url).get(), auth = true)
    }

    private suspend inline fun <reified B, reified T> post(path: String, body: B, auth: Boolean = true): T =
        execute(Request.Builder().url(baseUrl + path).post(encode(body)), auth)

    private suspend inline fun <reified B, reified T> send(method: String, path: String, body: B): T =
        execute(Request.Builder().url(baseUrl + path).method(method, encode(body)), auth = true)

    private suspend fun sendUnit(method: String, path: String) {
        val body: RequestBody? = if (method == "POST") "{}".toRequestBody(jsonType) else null
        raw(Request.Builder().url(baseUrl + path).method(method, body), auth = true)
    }

    private inline fun <reified B> encode(body: B): RequestBody = json.encodeToString(body).toRequestBody(jsonType)

    private suspend inline fun <reified T> execute(builder: Request.Builder, auth: Boolean): T =
        json.decodeFromString(raw(builder, auth))

    private suspend fun raw(builder: Request.Builder, auth: Boolean): String {
        if (auth) {
            val token = tokenProvider() ?: throw ApiException(401, "Create a profile first")
            builder.header("Authorization", "Bearer $token")
        }
        return withContext(Dispatchers.IO) {
            http.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = runCatching { json.decodeFromString<ErrorResponse>(text).detail }.getOrNull()
                    throw ApiException(response.code, detail ?: "Server error ${response.code}")
                }
                text
            }
        }
    }
}

fun Throwable.userMessage(): String = when (this) {
    is ApiException -> message ?: "Something went wrong"
    is IOException -> "Can't reach the server. Check your connection."
    else -> message ?: "Something went wrong"
}
