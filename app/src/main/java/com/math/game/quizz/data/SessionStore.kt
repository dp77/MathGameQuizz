package com.math.game.quizz.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Keeps finished games in a JSON file in the app's private storage.
 * A file is plenty for a few thousand small records and avoids an annotation processor.
 */
class SessionStore(context: Context) {
    private val file = File(context.filesDir, "sessions.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()
    private val _sessions = MutableStateFlow<List<SessionRecord>>(emptyList())
    val sessions: StateFlow<List<SessionRecord>> = _sessions.asStateFlow()
    private var loaded = false

    suspend fun load() = mutex.withLock { loadLocked() }

    private suspend fun loadLocked() {
        if (loaded) return
        _sessions.value = withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString<List<SessionRecord>>(file.readText()) }.getOrDefault(emptyList())
        }
        loaded = true
    }

    suspend fun add(record: SessionRecord) = mutex.withLock {
        loadLocked()
        val updated = (listOf(record) + _sessions.value).take(MAX_RECORDS)
        _sessions.value = updated
        withContext(Dispatchers.IO) {
            val tmp = File(file.parentFile, "sessions.json.tmp")
            tmp.writeText(json.encodeToString(updated))
            tmp.renameTo(file)
        }
    }

    fun best(mode: GameMode): SessionRecord? = _sessions.value.filter { it.mode == mode }.maxByOrNull { it.score }

    companion object {
        const val MAX_RECORDS = 3_000
    }
}
