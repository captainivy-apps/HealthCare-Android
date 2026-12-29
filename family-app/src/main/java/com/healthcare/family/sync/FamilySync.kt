package com.healthcare.family.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.healthcare.family.FamilyApp
import com.healthcare.family.MainActivity
import com.healthcare.family.data.FamilyCalc
import java.io.IOException
import java.util.concurrent.TimeUnit

const val CHANNEL_FAMILY_ALERTS = "family_alerts"

object FamilySyncScheduler {
    fun schedulePeriodic(context: Context) {
        val req = PeriodicWorkRequestBuilder<FamilySyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("family_sync_periodic", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun syncNow(context: Context) {
        val req = OneTimeWorkRequestBuilder<FamilySyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("family_sync_now", ExistingWorkPolicy.REPLACE, req)
    }
}

class FamilySyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as FamilyApp
        val repo = app.repository
        if (repo.serverUrl().isNullOrBlank()) return Result.success()
        return try {
            val bindings = repo.getBindings().filter { it.status == "active" }
            val prefs = applicationContext.getSharedPreferences("family_prefs", Context.MODE_PRIVATE)
            val notified = (prefs.getStringSet("notified_keys", emptySet()) ?: emptySet()).toMutableSet()
            for (b in bindings) {
                val data = try {
                    repo.refreshElder(b.counterpartId)
                } catch (e: Exception) {
                    continue
                }
                for (member in data.members) {
                    val alerts = FamilyCalc.alertsFor(member)
                    for ((key, title, text) in alerts) {
                        if (key !in notified) {
                            notify(applicationContext, key.hashCode(), title, text)
                            notified += key
                        }
                    }
                }
            }
            // Keep the dedup set bounded; keys contain dates/ids so stale entries are harmless.
            val trimmed = if (notified.size > 500) notified.toList().takeLast(400).toSet() else notified
            prefs.edit().putStringSet("notified_keys", trimmed).apply()
            Result.success()
        } catch (e: IOException) {
            if (runAttemptCount < 3) Result.retry() else Result.success()
        } catch (e: Exception) {
            Result.success()
        }
    }

    private fun notify(context: Context, id: Int, title: String, text: String) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val pi = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_FAMILY_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            nm.notify(id, n)
        } catch (e: SecurityException) {
        }
    }
}

fun createFamilyNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val nm = context.getSystemService(NotificationManager::class.java)
    val ch = NotificationChannel(CHANNEL_FAMILY_ALERTS, "长辈健康提醒", NotificationManager.IMPORTANCE_HIGH).apply {
        description = "漏服、复查临近、余药不足时提醒您"
        enableVibration(true)
    }
    nm.createNotificationChannel(ch)
}
