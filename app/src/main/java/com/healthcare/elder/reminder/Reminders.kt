package com.healthcare.elder.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.healthcare.elder.HealthApp
import com.healthcare.elder.MainActivity
import com.healthcare.elder.R
import com.healthcare.elder.data.AppDatabase
import com.healthcare.elder.data.MedicationEntity
import com.healthcare.elder.data.ScheduleEntity
import com.healthcare.elder.data.TimeFmt
import com.healthcare.elder.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

const val CHANNEL_REMINDERS = "medication_reminders"
const val ACTION_ALARM = "com.healthcare.elder.ALARM"
const val ACTION_TAKE = "com.healthcare.elder.TAKE"
const val ACTION_SKIP = "com.healthcare.elder.SKIP"
const val ACTION_SNOOZE10 = "com.healthcare.elder.SNOOZE10"
const val ACTION_SNOOZE30 = "com.healthcare.elder.SNOOZE30"

private const val EXTRA_SCHEDULE_ID = "schedule_id"
private const val EXTRA_PLANNED_AT = "planned_at"

class ReminderScheduler(private val context: Context, private val db: AppDatabase) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun rescheduleAllAsync() {
        scope.launch { rescheduleAll() }
    }

    suspend fun rescheduleAll() {
        val meds = db.medicationDao().getAll().associateBy { it.id }
        val schedules = db.scheduleDao().getAll().filter { it.enabled && !it.deleted }
        val now = System.currentTimeMillis()
        val activeIds = mutableSetOf<String>()
        for (s in schedules) {
            val med = meds[s.medicationId] ?: continue
            if (med.deleted || !med.active) continue
            if (!withinCourse(s, med, now)) continue
            activeIds += s.id
            scheduleNext(s, med, now)
        }
        // Cancel alarms of schedules that no longer exist or are disabled.
        db.scheduleDao().getAll().forEach { s ->
            if (s.id !in activeIds) cancelAlarm(s.id)
        }
    }

    private fun withinCourse(s: ScheduleEntity, med: MedicationEntity, triggerAt: Long): Boolean {
        val date = TimeFmt.dateOf(triggerAt).toString()
        if (med.startDate.isNotBlank() && date < med.startDate) return false
        if (med.endDate.isNotBlank() && date > med.endDate) return false
        return true
    }

    suspend fun scheduleNext(s: ScheduleEntity, med: MedicationEntity, afterMillis: Long) {
        val triggerAt = TimeFmt.nextOccurrence(s.timeOfDay, afterMillis)
        if (med.startDate.isNotBlank() && TimeFmt.dateOf(triggerAt).toString() < med.startDate) return
        if (!withinCourse(s, med, triggerAt)) return
        setAlarm(triggerAt, alarmPendingIntent(s.id, triggerAt, s.id.hashCode()))
    }

    fun scheduleSnooze(scheduleId: String, plannedAt: Long, minutes: Int) {
        val triggerAt = System.currentTimeMillis() + minutes * 60_000L
        val rc = "$scheduleId:snooze:$plannedAt:$minutes".hashCode()
        setAlarm(triggerAt, alarmPendingIntent(scheduleId, plannedAt, rc))
    }

    fun cancelAlarm(scheduleId: String) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context, scheduleId.hashCode(),
            alarmIntent(scheduleId, 0L).setAction(ACTION_ALARM).setData(reminderUri(scheduleId)),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pi != null) am.cancel(pi)
    }

    private fun reminderUri(scheduleId: String): Uri = Uri.parse("healthcare://reminder/$scheduleId")

    private fun alarmIntent(scheduleId: String, plannedAt: Long): Intent =
        Intent(context, ReminderReceiver::class.java)
            .putExtra(EXTRA_SCHEDULE_ID, scheduleId)
            .putExtra(EXTRA_PLANNED_AT, plannedAt)

    private fun alarmPendingIntent(scheduleId: String, plannedAt: Long, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            alarmIntent(scheduleId, plannedAt).setAction(ACTION_ALARM).setData(reminderUri(scheduleId)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun setAlarm(triggerAt: Long, pi: PendingIntent) {
        val am = context.getSystemService(AlarmManager::class.java)
        val showPi = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exact) {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showPi), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as HealthApp
        val c = app.container
        val scheduleId = intent.getStringExtra(EXTRA_SCHEDULE_ID) ?: run { pending.finish(); return }
        val plannedAt = intent.getLongExtra(EXTRA_PLANNED_AT, 0L)
        val action = intent.action ?: ACTION_ALARM
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = c.db
                val schedule = db.scheduleDao().getById(scheduleId)
                val med = schedule?.let { db.medicationDao().getById(it.medicationId) }
                if (schedule == null || schedule.deleted || !schedule.enabled || med == null || med.deleted || !med.active) {
                    return@launch
                }
                val memberName = db.profileDao().getById(med.userId)?.name.orEmpty()
                val nm = NotificationManagerCompat.from(context)
                when (action) {
                    ACTION_ALARM -> {
                        val date = TimeFmt.dateOf(plannedAt)
                        val time = schedule.timeOfDay
                        val plan = TimeFmt.plannedAt(date.toString(), time)
                        val withinStart = med.startDate.isBlank() || date.toString() >= med.startDate
                        val withinEnd = med.endDate.isBlank() || date.toString() <= med.endDate
                        if (withinStart && withinEnd && nm.areNotificationsEnabled()) {
                            showReminderNotification(context, schedule, med, plan, memberName)
                        }
                        // Always pre-schedule the next day so the chain never breaks.
                        c.scheduler.scheduleNext(schedule, med, plannedAt + 60_000L)
                    }
                    ACTION_TAKE, ACTION_SKIP -> {
                        val date = TimeFmt.dateOf(plannedAt).toString()
                        val time = schedule.timeOfDay
                        val status = when {
                            action == ACTION_SKIP -> "SKIPPED"
                            System.currentTimeMillis() - plannedAt > 30 * 60_000L -> "LATE"
                            else -> "TAKEN"
                        }
                        c.repository.recordLog(med.userId, schedule.id, med.id, date, time, plannedAt, status)
                        nm.cancel(notificationId(scheduleId, plannedAt))
                        SyncScheduler.requestSync(context)
                        Unit
                    }
                    ACTION_SNOOZE10 -> {
                        nm.cancel(notificationId(scheduleId, plannedAt))
                        c.scheduler.scheduleSnooze(scheduleId, plannedAt, 10)
                    }
                    ACTION_SNOOZE30 -> {
                        nm.cancel(notificationId(scheduleId, plannedAt))
                        c.scheduler.scheduleSnooze(scheduleId, plannedAt, 30)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun notificationId(scheduleId: String, plannedAt: Long): Int = "$scheduleId:$plannedAt".hashCode()

        private fun actionPendingIntent(context: Context, action: String, scheduleId: String, plannedAt: Long): PendingIntent {
            val intent = Intent(context, ReminderReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_SCHEDULE_ID, scheduleId)
                .putExtra(EXTRA_PLANNED_AT, plannedAt)
            return PendingIntent.getBroadcast(
                context, "$action:$scheduleId:$plannedAt".hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun showReminderNotification(context: Context, schedule: ScheduleEntity, med: MedicationEntity, plannedAt: Long, memberName: String = "") {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val contentIntent = PendingIntent.getActivity(
                context, 1,
                Intent(context, MainActivity::class.java).apply {
                    this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }, flags,
            )
            val title = if (memberName.isBlank()) "该吃药了：${med.name}" else "该吃药了（$memberName）：${med.name}"
            val dose = if (med.dose.isBlank()) "" else " · ${med.dose}"
            val text = "${schedule.timeOfDay}$dose · ${med.mealRelation}" + if (med.instruction.isBlank()) "" else "（${med.instruction}）"
            val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText("$title\n$text\n\n请按时服药，并点击下方按钮记录。"))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(false)
                .setOngoing(true)
                .setContentIntent(contentIntent)
                .setFullScreenIntent(contentIntent, true)
                .addAction(0, "已服用", actionPendingIntent(context, ACTION_TAKE, schedule.id, plannedAt))
                .addAction(0, "稍后10分钟", actionPendingIntent(context, ACTION_SNOOZE10, schedule.id, plannedAt))
                .addAction(0, "稍后30分钟", actionPendingIntent(context, ACTION_SNOOZE30, schedule.id, plannedAt))
                .addAction(0, "跳过", actionPendingIntent(context, ACTION_SKIP, schedule.id, plannedAt))
                .build()
            try {
                NotificationManagerCompat.from(context).notify(notificationId(schedule.id, plannedAt), notification)
            } catch (e: SecurityException) {
                // Notification permission revoked between check and notify: ignore silently.
            }
        }
    }
}

/** Re-schedules every alarm after reboot, time change, timezone change or app update. */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HealthApp
        app.container.scheduler.rescheduleAllAsync()
    }
}

fun createNotificationChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val nm = context.getSystemService(NotificationManager::class.java)
    val reminder = NotificationChannel(
        CHANNEL_REMINDERS, "服药提醒", NotificationManager.IMPORTANCE_HIGH
    ).apply {
        description = "按时提醒服药，支持稍后提醒与服药打卡"
        enableVibration(true)
        lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        setSound(
            android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM),
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
    }
    nm.createNotificationChannel(reminder)
    val general = NotificationChannel("family_sync", "家庭共享通知", NotificationManager.IMPORTANCE_DEFAULT).apply {
        description = "家属绑定、同步状态等提示"
    }
    nm.createNotificationChannel(general)
}
