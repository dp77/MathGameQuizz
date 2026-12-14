package com.math.game.quizz.network

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Messages the server sends during an online duel. */
sealed interface DuelEvent {
    data object Connected : DuelEvent
    data object Waiting : DuelEvent
    data class Room(val code: String) : DuelEvent
    data class Matched(val opponent: UserDto, val durationMs: Long, val startsInMs: Long, val ranked: Boolean) : DuelEvent
    data class Question(val index: Int, val text: String, val answerLength: Int) : DuelEvent
    data class AnswerResult(val index: Int, val correct: Boolean) : DuelEvent
    data class Progress(val you: Int, val opponent: Int) : DuelEvent
    data class Finished(
        val you: Int,
        val opponent: Int,
        val outcome: String,
        val ratingBefore: Int,
        val ratingAfter: Int,
        val ranked: Boolean,
    ) : DuelEvent
    data object OpponentLeft : DuelEvent
    data class Error(val message: String) : DuelEvent
    data class Closed(val reason: String?) : DuelEvent
}

class DuelConnection internal constructor(private val socket: WebSocket) {
    fun answer(index: Int, value: Int) = send(buildJsonObject { put("type", "answer"); put("index", index); put("value", value) })
    fun skip(index: Int) = send(buildJsonObject { put("type", "skip"); put("index", index) })
    fun close() { socket.close(1000, "bye") }
    private fun send(obj: JsonObject) { socket.send(obj.toString()) }
}

class DuelSocket(private val http: OkHttpClient, private val json: Json) {
    /** Opens the socket; the first emitted value is the connection handle wrapped in [Connected]. */
    fun connect(url: String, onOpen: (DuelConnection) -> Unit): Flow<DuelEvent> = callbackFlow {
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                onOpen(DuelConnection(webSocket))
                trySend(DuelEvent.Connected)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                parse(text)?.let { trySend(it) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                trySend(DuelEvent.Closed(reason.ifBlank { null }))
                close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                trySend(DuelEvent.Error(t.userMessage()))
                close()
            }
        }
        val socket = http.newWebSocket(Request.Builder().url(url).build(), listener)
        awaitClose { socket.close(1000, null) }
    }

    private fun parse(text: String): DuelEvent? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        fun s(k: String) = o.getValue(k).jsonPrimitive.content
        fun i(k: String) = o.getValue(k).jsonPrimitive.int
        fun l(k: String) = o.getValue(k).jsonPrimitive.long
        fun b(k: String) = o.getValue(k).jsonPrimitive.boolean
        when (s("type")) {
            "waiting" -> DuelEvent.Waiting
            "room" -> DuelEvent.Room(s("code"))
            "matched" -> DuelEvent.Matched(
                json.decodeFromJsonElement(UserDto.serializer(), o.getValue("opponent")),
                l("duration_ms"), l("starts_in_ms"), b("ranked"),
            )
            "question" -> DuelEvent.Question(i("index"), s("text"), i("answer_length"))
            "answer_result" -> DuelEvent.AnswerResult(i("index"), b("correct"))
            "progress" -> DuelEvent.Progress(i("you"), i("opponent"))
            "finished" -> DuelEvent.Finished(
                i("you"), i("opponent"), s("outcome"), i("rating_before"), i("rating_after"), b("ranked"),
            )
            "opponent_left" -> DuelEvent.OpponentLeft
            "error" -> DuelEvent.Error(s("message"))
            else -> null
        }
    }.getOrNull()
}
