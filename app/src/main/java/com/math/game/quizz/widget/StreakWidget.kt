package com.math.game.quizz.widget

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.math.game.quizz.MainActivity
import com.math.game.quizz.MathGameApp
import com.math.game.quizz.data.Days
import com.math.game.quizz.engine.StreakLogic
import kotlinx.coroutines.flow.first

/** Home-screen widget showing the daily streak and whether today's workout is done. */
class StreakWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as MathGameApp).container
        val stored = container.settings.streak.first()
        val today = Days.today()
        val streak = StreakLogic.displayed(stored, today)
        val done = stored.lastCompletedDay == today
        provideContent {
            GlanceTheme {
                Column(
                    modifier = GlanceModifier.fillMaxSize()
                        .background(GlanceTheme.colors.primaryContainer)
                        .cornerRadius(16.dp)
                        .padding(12.dp)
                        .clickable(actionStartActivity<MainActivity>()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "$streak",
                        style = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onPrimaryContainer),
                    )
                    Text(
                        "day streak",
                        style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onPrimaryContainer),
                    )
                    Text(
                        if (done) "Done today" else "Play today's workout",
                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onPrimaryContainer),
                    )
                }
            }
        }
    }

    companion object {
        /** Redraws every placed widget; call after the streak changes. */
        suspend fun refresh(context: Context) {
            runCatching { StreakWidget().updateAll(context) }
        }
    }
}

class StreakWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StreakWidget()
}
