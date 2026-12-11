package com.math.game.quizz.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.math.game.quizz.MainActivity
import com.math.game.quizz.MathGameApp
import com.math.game.quizz.R
import com.math.game.quizz.data.Days
import kotlinx.coroutines.flow.first
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Daily practice reminder and duel-challenge alerts, both run by WorkManager. */
object Reminders {
    const val CHANNEL_DAILY = "daily_reminder"
    const val CHANNEL_CHALLENGES = "challenges"
    private const val WORK_DAILY = "daily_reminder"
    private const val WORK_CHALLENGES = "challenge_check"
    private const val ID_DAILY = 1

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DAILY, "Daily reminder", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "A nudge to play your daily workout and keep your streak." },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_CHALLENGES, "Duel challenges", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "When a friend challenges you to a duel." },
        )
    }

    fun canNotify(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Schedules the daily reminder at [hour] local time, or cancels it. */
    fun scheduleDaily(context: Context, enabled: Boolean, hour: Int) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) { wm.cancelUniqueWork(WORK_DAILY); return }
        val now = Calendar.getInstance()
        val next = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
        }
        val request = PeriodicWorkRequestBuilder<DailyReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(next.timeInMillis - now.timeInMillis, TimeUnit.MILLISECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_DAILY, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Checks for new duel challenges about every 15 minutes (WorkManager's shortest period). */
    fun scheduleChallengeChecks(context: Context) {
        val request = PeriodicWorkRequestBuilder<ChallengeCheckWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_CHALLENGES, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    @SuppressLint("MissingPermission") // checked by canNotify()
    internal fun notify(context: Context, id: Int, channel: String, title: String, text: String, link: Uri? = null) {
        if (!canNotify(context)) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (link != null) { action = Intent.ACTION_VIEW; data = link }
        }
        val pending = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission was revoked between the check and the call.
        }
    }

    internal fun dailyId() = ID_DAILY
}

class DailyReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as MathGameApp).container
        val streak = c.settings.streak.first()
        if (streak.lastCompletedDay == Days.today()) return Result.success() // already played today
        val text = if (streak.current > 0) "Keep your ${streak.current}-day streak going with today's workout."
        else "Today's workout takes about three minutes."
        Reminders.notify(applicationContext, Reminders.dailyId(), Reminders.CHANNEL_DAILY, "Time for your daily workout", text)
        return Result.success()
    }
}

class ChallengeCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as MathGameApp).container
        if (c.settings.account.first() == null) return Result.success()
        val incoming = try { c.api.challenges().incoming } catch (_: Exception) { return Result.retry() }
        val prefs = applicationContext.getSharedPreferences("challenge_alerts", Context.MODE_PRIVATE)
        val seen = prefs.getStringSet("seen", emptySet()).orEmpty()
        val fresh = incoming.filter { it.id !in seen }
        fresh.forEach { ch ->
            Reminders.notify(
                applicationContext, 1000 + (ch.id.hashCode() and 0xffff), Reminders.CHANNEL_CHALLENGES,
                "${ch.from.username} challenged you", "Tap to join the duel. Room ${ch.code}.",
                Uri.parse("mathgamequizz://duel/${ch.code}"),
            )
        }
        // Remember only challenges that are still open, so the set stays small.
        prefs.edit().putStringSet("seen", incoming.map { it.id }.toSet()).apply()
        return Result.success()
    }
}
