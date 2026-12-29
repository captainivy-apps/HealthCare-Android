package com.healthcare.elder.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.healthcare.core.network.PushChangeDto
import com.healthcare.elder.HealthApp
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class SyncResult(val success: Boolean, val message: String, val retryable: Boolean = false)

object SyncEngine {
    suspend fun sync(context: Context): SyncResult {
        val app = context.applicationContext as HealthApp
        val c = app.container
        val repo = c.repository
        if (!repo.shareEnabled) return SyncResult(true, "未开启家属查看")
        val baseUrl = repo.serverUrl.trim().trimEnd('/')
        if (!baseUrl.startsWith("https://") && !baseUrl.startsWith("http://")) {
            repo.lastSyncMessage = "请先在“我的”中设置服务器地址"
            return SyncResult(false, repo.lastSyncMessage)
        }
        try {
            repo.ensureProfiles()
            val api = c.api()
            if (c.identity.deviceId == null || c.identity.role != "elder" || c.identity.baseUrl != baseUrl) {
                c.identity.ensureRegistered(api, "elder", "长辈设备")
            }
            val changes = buildChanges(c)
            if (changes.isNotEmpty()) {
                changes.chunked(200).forEach { chunk ->
                    api.push(chunk)
                }
            }
            val now = System.currentTimeMillis()
            repo.lastSyncAt = now
            repo.lastSyncMessage = "已同步"
            return SyncResult(true, "已同步")
        } catch (e: IOException) {
            repo.lastSyncMessage = "网络不可用，稍后自动重试"
            return SyncResult(false, repo.lastSyncMessage, retryable = true)
        } catch (e: Exception) {
            repo.lastSyncMessage = e.message ?: "同步失败"
            return SyncResult(false, repo.lastSyncMessage)
        }
    }

    private suspend fun buildChanges(c: com.healthcare.elder.AppContainer): List<PushChangeDto> {
        val db = c.db
        val out = mutableListOf<PushChangeDto>()
        fun str(b: JsonObjectBuilder, k: String, v: String) { b.put(k, JsonPrimitive(v)) }
        fun num(b: JsonObjectBuilder, k: String, v: Int) { b.put(k, JsonPrimitive(v)) }
        fun lng(b: JsonObjectBuilder, k: String, v: Long) { b.put(k, JsonPrimitive(v)) }
        fun bool(b: JsonObjectBuilder, k: String, v: Boolean) { b.put(k, JsonPrimitive(v)) }

        db.profileDao().getAllIncludingDeleted().forEach { p ->
            out += PushChangeDto("profile", p.id, p.version, p.deleted, buildJsonObject {
                str(this, "name", p.name)
                str(this, "avatar", p.avatar)
                num(this, "avatar_color", p.avatarColor)
                str(this, "relation", p.relation)
                put("birth_year", p.birthYear?.let { JsonPrimitive(it) } ?: JsonNull)
                str(this, "sex", p.sex)
                str(this, "conditions", p.conditionsCsv)
                str(this, "allergies", p.allergies)
                str(this, "timezone", p.timezone)
            })
        }
        db.medicationDao().getAll().forEach { m ->
            out += PushChangeDto("medication", m.id, m.version, m.deleted, buildJsonObject {
                str(this, "user_id", m.userId)
                str(this, "name", m.name)
                str(this, "generic_name", m.genericName)
                str(this, "spec", m.spec)
                str(this, "dose", m.dose)
                str(this, "meal_relation", m.mealRelation)
                str(this, "instruction", m.instruction)
                str(this, "start_date", m.startDate)
                str(this, "end_date", m.endDate)
                put("stock_qty", m.stockQty?.let { JsonPrimitive(it) } ?: JsonNull)
                put("daily_use", m.dailyUse?.let { JsonPrimitive(it) } ?: JsonNull)
                num(this, "refill_threshold", m.refillThreshold)
                str(this, "note", m.note)
                bool(this, "active", m.active)
            })
        }
        db.scheduleDao().getAll().forEach { s ->
            out += PushChangeDto("medication_schedule", s.id, s.version, s.deleted, buildJsonObject {
                str(this, "medication_id", s.medicationId)
                str(this, "time_of_day", s.timeOfDay)
                bool(this, "enabled", s.enabled)
            })
        }
        db.logDao().getAll().forEach { l ->
            out += PushChangeDto("medication_log", l.id, l.version, l.deleted, buildJsonObject {
                str(this, "user_id", l.userId)
                str(this, "schedule_id", l.scheduleId)
                str(this, "medication_id", l.medicationId)
                lng(this, "planned_at", l.plannedAt)
                str(this, "local_date", l.localDate)
                str(this, "local_time", l.localTime)
                str(this, "status", l.status)
                lng(this, "acted_at", l.actedAt)
                str(this, "note", l.note)
            })
        }
        db.followupDao().getAll().forEach { f ->
            out += PushChangeDto("followup", f.id, f.version, f.deleted, buildJsonObject {
                str(this, "user_id", f.userId)
                str(this, "title", f.title)
                str(this, "hospital", f.hospital)
                str(this, "dept", f.dept)
                str(this, "due_date", f.dueDate)
                num(this, "advance_days", f.advanceDays)
                str(this, "note", f.note)
                bool(this, "done", f.done)
            })
        }
        return out
    }
}

object SyncScheduler {
    fun requestSync(context: Context) {
        val app = context.applicationContext as HealthApp
        if (!app.container.repository.shareEnabled) return
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("elder_sync_now", ExistingWorkPolicy.REPLACE, req)
    }

    fun enablePeriodic(context: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("elder_sync_periodic", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun disablePeriodic(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("elder_sync_periodic")
        WorkManager.getInstance(context).cancelUniqueWork("elder_sync_now")
    }
}

class SyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val r = SyncEngine.sync(applicationContext)
        return if (r.success) Result.success() else if (r.retryable && runAttemptCount < 5) Result.retry() else Result.success()
    }
}
