package com.math.game.quizz

import android.app.Application
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.notify.Reminders

class MathGameApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Reminders.createChannels(this)
    }
}
