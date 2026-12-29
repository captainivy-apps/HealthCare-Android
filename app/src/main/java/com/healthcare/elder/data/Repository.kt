package com.healthcare.elder.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

object TimeFmt {
    val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun today(): String = LocalDate.now().format(DATE)
    fun nowTime(): String = LocalTime.now().format(TIME)

    fun plannedAt(date: String, time: String, zone: ZoneId = ZoneId.systemDefault()): Long =
        LocalDate.parse(date, DATE).atTime(LocalTime.parse(time, TIME)).atZone(zone).toInstant().toEpochMilli()

    fun dateOf(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()

    fun dateTimeText(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val dt = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDateTime()
        return "${dt.monthValue}月${dt.dayOfMonth}日 ${dt.format(TIME)}"
    }

    /** Next occurrence of HH:mm strictly after [afterMillis] in the given zone. */
    fun nextOccurrence(time: String, afterMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val after = Instant.ofEpochMilli(afterMillis).atZone(zone)
        val t = LocalTime.parse(time, TIME)
        val sameDay = after.toLocalDate().atTime(t).atZone(zone).toInstant().toEpochMilli()
        return if (sameDay > afterMillis) sameDay
        else after.toLocalDate().plusDays(1).atTime(t).atZone(zone).toInstant().toEpochMilli()
    }
}

data class AvatarOption(val emoji: String, val label: String)
val AVATAR_OPTIONS = listOf(
    AvatarOption("👨", "男士"), AvatarOption("👩", "女士"), AvatarOption("🧓", "长辈"),
    AvatarOption("👴", "爷爷"), AvatarOption("👵", "奶奶"), AvatarOption("👦", "男孩"),
    AvatarOption("👧", "女孩"), AvatarOption("🧑", "家人"), AvatarOption("👤", "默认"),
)

class ElderRepository(context: Context, val db: AppDatabase) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("elder_prefs", Context.MODE_PRIVATE)

    // ---- preferences ----
    var fontScale: Float
        get() = prefs.getFloat("font_scale", 1.0f)
        set(v) = prefs.edit().putFloat("font_scale", v).apply()

    var shareEnabled: Boolean
        get() = prefs.getBoolean("share_enabled", false)
        set(v) = prefs.edit().putBoolean("share_enabled", v).apply()

    var graceHours: Int
        get() = prefs.getInt("grace_hours", 2)
        set(v) = prefs.edit().putInt("grace_hours", v).apply()

    var lastSyncAt: Long
        get() = prefs.getLong("last_sync_at", 0L)
        set(v) = prefs.edit().putLong("last_sync_at", v).apply()

    var lastSyncMessage: String
        get() = prefs.getString("last_sync_message", "") ?: ""
        set(v) = prefs.edit().putString("last_sync_message", v).apply()

    var cachedSettingsJson: String
        get() = prefs.getString("share_settings", "") ?: ""
        set(v) = prefs.edit().putString("share_settings", v).apply()

    /** Backend base URL configured by the user in "我的 → 服务器地址" (no hardcoded URL). */
    var serverUrl: String
        get() = prefs.getString("server_url", "") ?: ""
        set(v) = prefs.edit().putString("server_url", v.trim().trimEnd('/')).apply()

    var activeUserId: String
        get() = prefs.getString("active_user_id", "") ?: ""
        set(v) = prefs.edit().putString("active_user_id", v).apply()

    var lastBackupAt: Long
        get() = prefs.getLong("last_backup_at", 0L)
        set(v) = prefs.edit().putLong("last_backup_at", v).apply()

    // ---- observe ----
    val profiles = db.profileDao().observeAll()
    val schedules = db.scheduleDao().observeActive()
    val allLogs = db.logDao().observeAll()
    fun medications(userId: String) = db.medicationDao().observeActive(userId)
    fun followups(userId: String) = db.followupDao().observeActive(userId)
    fun reports(userId: String) = db.reportDao().observeActive(userId)

    /** Creates the first member ("我") when the database has no profiles. Returns all active profiles. */
    suspend fun ensureProfiles(): List<ProfileEntity> {
        var list = db.profileDao().getAll()
        if (list.isEmpty()) {
            val p = ProfileEntity(
                id = UUID.randomUUID().toString(), name = "我", avatar = "👤", avatarColor = 0,
                timezone = ZoneId.systemDefault().id,
            )
            db.profileDao().upsert(p)
            list = listOf(p)
        }
        if (list.none { it.id == activeUserId }) {
            activeUserId = list.first().id
        }
        return list
    }

    // ---- profiles ----
    suspend fun addProfile(name: String, avatar: String, color: Int, relation: String, birthYear: Int? = null): String {
        val id = UUID.randomUUID().toString()
        db.profileDao().upsert(
            ProfileEntity(
                id = id, name = name.trim().ifBlank { "家人" }, avatar = avatar, avatarColor = color,
                relation = relation, birthYear = birthYear, timezone = ZoneId.systemDefault().id,
            )
        )
        return id
    }

    suspend fun saveProfile(userId: String, update: (ProfileEntity) -> ProfileEntity) {
        val current = db.profileDao().getById(userId) ?: return
        db.profileDao().upsert(update(current).copy(version = current.version + 1, updatedAt = System.currentTimeMillis()))
    }

    /** Deletes a member together with their medications, schedules, logs, follow-ups and reports. */
    suspend fun deleteProfile(userId: String) {
        val now = System.currentTimeMillis()
        db.profileDao().getById(userId)?.let {
            db.profileDao().upsert(it.copy(deleted = true, version = it.version + 1, updatedAt = now))
        }
        db.medicationDao().getAll().filter { it.userId == userId && !it.deleted }.forEach {
            db.medicationDao().upsert(it.copy(deleted = true, active = false, version = it.version + 1, updatedAt = now))
        }
        db.scheduleDao().getAll().forEach { s ->
            val med = db.medicationDao().getById(s.medicationId)
            if (med != null && med.userId == userId && !s.deleted) {
                db.scheduleDao().upsert(s.copy(deleted = true, enabled = false, version = s.version + 1, updatedAt = now))
            }
        }
        db.followupDao().getAll().filter { it.userId == userId && !it.deleted }.forEach {
            db.followupDao().upsert(it.copy(deleted = true, version = it.version + 1, updatedAt = now))
        }
        db.reportDao().getAll().filter { it.userId == userId && !it.deleted }.forEach {
            db.reportDao().upsert(it.copy(deleted = true, updatedAt = now))
        }
        if (activeUserId == userId) {
            activeUserId = db.profileDao().getAll().firstOrNull()?.id.orEmpty()
        }
    }

    // ---- medications ----
    suspend fun addMedication(
        userId: String, name: String, genericName: String, spec: String, dose: String,
        mealRelation: String, instruction: String, times: List<String>, startDate: String,
        endDate: String, stockQty: Int?, dailyUse: Double?, refillThreshold: Int, note: String,
    ): String {
        val now = System.currentTimeMillis()
        val medId = UUID.randomUUID().toString()
        db.medicationDao().upsert(
            MedicationEntity(
                id = medId, userId = userId, name = name, genericName = genericName, spec = spec, dose = dose,
                mealRelation = mealRelation, instruction = instruction, startDate = startDate, endDate = endDate,
                stockQty = stockQty, dailyUse = dailyUse, refillThreshold = refillThreshold, note = note,
                version = 1, updatedAt = now,
            )
        )
        val schedules = times.distinct().sorted().map { t ->
            ScheduleEntity(id = UUID.randomUUID().toString(), medicationId = medId, timeOfDay = t, version = 1, updatedAt = now)
        }
        db.scheduleDao().upsertAll(schedules)
        return medId
    }

    suspend fun deleteMedication(med: MedicationEntity) {
        val now = System.currentTimeMillis()
        db.medicationDao().upsert(med.copy(deleted = true, active = false, version = med.version + 1, updatedAt = now))
        db.scheduleDao().getByMedication(med.id).forEach { s ->
            db.scheduleDao().upsert(s.copy(deleted = true, enabled = false, version = s.version + 1, updatedAt = now))
        }
    }

    // ---- logs ----
    fun logId(scheduleId: String, date: String, time: String) = "$scheduleId:$date:$time"

    suspend fun recordLog(
        userId: String, scheduleId: String, medId: String, date: String, time: String,
        plannedAt: Long, status: String, note: String = "",
    ) {
        val id = logId(scheduleId, date, time)
        val existing = db.logDao().getById(id)
        val now = System.currentTimeMillis()
        db.logDao().upsert(
            MedicationLogEntity(
                id = id, userId = userId, scheduleId = scheduleId, medicationId = medId, plannedAt = plannedAt,
                localDate = date, localTime = time, status = status, actedAt = now, note = note,
                version = (existing?.version ?: 0) + 1, updatedAt = now,
            )
        )
    }

    // ---- followups ----
    suspend fun addFollowup(userId: String, title: String, hospital: String, dept: String, dueDate: String, advanceDays: Int, note: String): String {
        val id = UUID.randomUUID().toString()
        db.followupDao().upsert(
            FollowupEntity(
                id = id, userId = userId, title = title, hospital = hospital, dept = dept, dueDate = dueDate,
                advanceDays = advanceDays, note = note, done = false, version = 1, updatedAt = System.currentTimeMillis(),
            )
        )
        return id
    }

    suspend fun toggleFollowupDone(f: FollowupEntity) {
        db.followupDao().upsert(f.copy(done = !f.done, version = f.version + 1, updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteFollowup(f: FollowupEntity) {
        db.followupDao().upsert(f.copy(deleted = true, version = f.version + 1, updatedAt = System.currentTimeMillis()))
    }

    // ---- reports ----
    suspend fun addReport(userId: String, title: String, examDate: String, hospital: String, note: String, photoUri: Uri?): String {
        val id = UUID.randomUUID().toString()
        val path = if (photoUri != null) copyReportPhoto(id, photoUri) else ""
        db.reportDao().upsert(
            ReportEntity(id = id, userId = userId, title = title, examDate = examDate, hospital = hospital, note = note, photoPath = path)
        )
        return id
    }

    private fun copyReportPhoto(id: String, uri: Uri): String {
        return try {
            val dir = File(appContext.filesDir, "reports").apply { mkdirs() }
            val file = File(dir, "$id.jpg")
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            file.absolutePath
        } catch (e: Exception) {
            ""
        }
    }

    suspend fun deleteReport(report: ReportEntity) {
        db.reportDao().upsert(report.copy(deleted = true, updatedAt = System.currentTimeMillis()))
        if (report.photoPath.isNotBlank()) runCatching { File(report.photoPath).delete() }
    }

    fun reportsDir(): File = File(appContext.filesDir, "reports").apply { mkdirs() }
}
