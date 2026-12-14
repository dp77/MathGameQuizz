package com.math.game.quizz.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.math.game.quizz.engine.Elo
import com.math.game.quizz.engine.StreakLogic
import com.math.game.quizz.engine.StreakState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

val Context.appDataStore by preferencesDataStore(name = "mathgamequizz")

class SettingsRepository(private val context: Context) {
    private val store get() = context.appDataStore

    private object Keys {
        val sound = booleanPreferencesKey("sound_on")
        val haptics = booleanPreferencesKey("haptics_on")
        val reminder = booleanPreferencesKey("reminder_on")
        val reminderHour = intPreferencesKey("reminder_hour")
        val level = intPreferencesKey("preferred_level")
        val adaptive = booleanPreferencesKey("adaptive")
        val onboarded = booleanPreferencesKey("onboarded")

        val streakCurrent = intPreferencesKey("streak_current")
        val streakBest = intPreferencesKey("streak_best")
        val streakLast = longPreferencesKey("streak_last_day")
        val streakFreezes = intPreferencesKey("streak_freezes")
        val streakToward = intPreferencesKey("streak_toward")

        val botRating = intPreferencesKey("bot_rating")

        val userId = stringPreferencesKey("user_id")
        val username = stringPreferencesKey("username")
        val token = stringPreferencesKey("token")
    }

    val settings: Flow<Settings> = store.data.map { p ->
        Settings(
            soundOn = p[Keys.sound] ?: true,
            hapticsOn = p[Keys.haptics] ?: true,
            reminderOn = p[Keys.reminder] ?: false,
            reminderHour = p[Keys.reminderHour] ?: 19,
            preferredLevel = p[Keys.level] ?: 3,
            adaptive = p[Keys.adaptive] ?: true,
            onboarded = p[Keys.onboarded] ?: false,
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun update(transform: (Settings) -> Settings) {
        store.edit { p ->
            val s = transform(
                Settings(
                    p[Keys.sound] ?: true, p[Keys.haptics] ?: true, p[Keys.reminder] ?: false,
                    p[Keys.reminderHour] ?: 19, p[Keys.level] ?: 3, p[Keys.adaptive] ?: true,
                    p[Keys.onboarded] ?: false,
                ),
            )
            p[Keys.sound] = s.soundOn
            p[Keys.haptics] = s.hapticsOn
            p[Keys.reminder] = s.reminderOn
            p[Keys.reminderHour] = s.reminderHour
            p[Keys.level] = s.preferredLevel
            p[Keys.adaptive] = s.adaptive
            p[Keys.onboarded] = s.onboarded
        }
    }

    val streak: Flow<StreakState> = store.data.map(::readStreak)

    private fun readStreak(p: Preferences) = StreakState(
        current = p[Keys.streakCurrent] ?: 0,
        best = p[Keys.streakBest] ?: 0,
        lastCompletedDay = p[Keys.streakLast],
        freezes = p[Keys.streakFreezes] ?: 0,
        daysTowardFreeze = p[Keys.streakToward] ?: 0,
    )

    suspend fun completeDaily(today: Long): StreakState {
        var result = StreakState()
        store.edit { p ->
            result = StreakLogic.onWorkoutCompleted(readStreak(p), today)
            p[Keys.streakCurrent] = result.current
            p[Keys.streakBest] = result.best
            result.lastCompletedDay?.let { p[Keys.streakLast] = it }
            p[Keys.streakFreezes] = result.freezes
            p[Keys.streakToward] = result.daysTowardFreeze
        }
        return result
    }

    val botRating: Flow<Int> = store.data.map { it[Keys.botRating] ?: Elo.DEFAULT_RATING }

    suspend fun setBotRating(rating: Int) {
        store.edit { it[Keys.botRating] = rating }
    }

    val account: Flow<Account?> = store.data.map { p ->
        val id = p[Keys.userId]; val name = p[Keys.username]; val token = p[Keys.token]
        if (id != null && name != null && token != null) Account(id, name, token) else null
    }

    suspend fun saveAccount(account: Account?) {
        store.edit { p ->
            if (account == null) {
                p.remove(Keys.userId); p.remove(Keys.username); p.remove(Keys.token)
            } else {
                p[Keys.userId] = account.userId
                p[Keys.username] = account.username
                p[Keys.token] = account.token
            }
        }
    }
}
