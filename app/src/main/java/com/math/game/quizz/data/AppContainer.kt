package com.math.game.quizz.data

import android.content.Context
import com.math.game.quizz.BuildConfig
import com.math.game.quizz.network.ApiClient
import com.math.game.quizz.network.ApiException
import com.math.game.quizz.network.DuelSocket
import com.math.game.quizz.network.ScoreRequest
import com.math.game.quizz.ui.Sounds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Manual dependency container: one instance per app process, created in [com.math.game.quizz.MathGameApp]. */
class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsRepository(context)
    val sessions = SessionStore(context)
    val api = ApiClient(BuildConfig.API_BASE_URL) { settings.account.first()?.token }
    val duelSocket = DuelSocket(api.http, api.json)
    val sounds = Sounds()

    init {
        appScope.launch { sessions.load() }
    }

    /** Saves a finished game locally and, when signed in, sends it to the server for boards and leagues. */
    fun recordSession(record: SessionRecord, day: String? = null) {
        appScope.launch {
            sessions.add(record)
            val apiName = record.mode.apiName ?: return@launch
            if (settings.account.first() == null) return@launch
            try {
                api.submitScore(
                    ScoreRequest(apiName, record.score, record.correct, record.wrong, record.durationMs, day),
                )
            } catch (e: ApiException) {
                if (e.code == 401) settings.saveAccount(null) // token no longer valid on the server
            } catch (_: Exception) {
                // Offline: the game is still saved on the device.
            }
        }
    }
}
