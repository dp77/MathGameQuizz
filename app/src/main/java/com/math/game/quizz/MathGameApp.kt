package com.math.game.quizz

import android.app.Application
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.notify.Reminders
import kotlinx.coroutines.launch

class MathGameApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Reminders.createChannels(this)
        Reminders.scheduleChallengeChecks(this)
        container.appScope.launch {
            val s = container.settings.current()
            Reminders.scheduleDaily(this@MathGameApp, s.reminderOn, s.reminderHour)
        }
    }
}
