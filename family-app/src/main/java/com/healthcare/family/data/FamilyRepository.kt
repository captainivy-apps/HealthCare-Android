package com.healthcare.family.data

import android.content.Context
import android.os.Build
import com.healthcare.core.network.ApiClient
import com.healthcare.core.network.ApiException
import com.healthcare.core.network.BindingDto
import com.healthcare.core.network.ChangeItemDto
import com.healthcare.core.network.DeviceIdentity
import com.healthcare.core.network.RedeemResponse
import com.healthcare.core.network.ShareSettingsDto
import com.healthcare.core.network.SnapshotResponse
import com.healthcare.core.network.SyncObjectDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

@Serializable
data class CachedElder(
    val elderId: String,
    val seq: Long = 0,
    val shared: ShareSettingsDto = ShareSettingsDto(),
    val objects: List<SyncObjectDto> = emptyList(),
    val refreshedAt: Long = 0,
)

fun JsonElement.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())
fun JsonObject.str(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: ""
fun JsonObject.intOrNull(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
fun JsonObject.doubleOrNull(k: String): Double? = (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()
fun JsonObject.longOrNull(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
fun JsonObject.bool(k: String): Boolean = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false

data class SyncMed(val id: String, val userId: String, val name: String, val dose: String, val spec: String, val mealRelation: String, val instruction: String, val stockQty: Int?, val dailyUse: Double?, val refillThreshold: Int, val active: Boolean)
data class SyncSchedule(val id: String, val medicationId: String, val timeOfDay: String, val enabled: Boolean)
data class SyncLog(val id: String, val userId: String, val scheduleId: String, val status: String, val localDate: String, val localTime: String, val actedAt: Long)
data class SyncFollowup(val id: String, val userId: String, val title: String, val dept: String, val hospital: String, val dueDate: String, val note: String, val done: Boolean, val advanceDays: Int)
data class SyncProfile(
    val id: String, val name: String, val avatar: String = "🧓", val avatarColor: Int = 0,
    val relation: String = "", val birthYear: Int? = null, val conditions: String = "", val allergies: String = "", val timezone: String = "Asia/Shanghai",
)

/** One member (爸爸 / 妈妈 / ...) of a bound elder device. */
data class MemberData(
    val elderId: String,
    val userId: String,
    val profile: SyncProfile?,
    val shared: ShareSettingsDto,
    val meds: List<SyncMed>,
    val schedules: List<SyncSchedule>,
    val logs: List<SyncLog>,
    val followups: List<SyncFollowup>,
) {
    val displayName: String get() = profile?.name?.takeIf { it.isNotBlank() } ?: "长辈"
    val avatar: String get() = profile?.avatar?.takeIf { it.isNotBlank() } ?: "🧓"
    fun logId(scheduleId: String, date: String, time: String) = "$scheduleId:$date:$time"
    fun med(id: String) = meds.firstOrNull { it.id == id }
}

enum class DoseStatus(val label: String) { PENDING("待服用"), TAKEN("已服用"), LATE("延迟服用"), SKIPPED("已跳过"), MISSED("可能漏服") }

data class DayDose(val schedule: SyncSchedule, val med: SyncMed, val plannedAt: Long, val status: DoseStatus)

data class ElderData(
    val elderId: String,
    val seq: Long,
    val shared: ShareSettingsDto,
    val refreshedAt: Long,
    val profiles: List<SyncProfile>,
    val allMeds: List<SyncMed>,
    val allSchedules: List<SyncSchedule>,
    val allLogs: List<SyncLog>,
    val allFollowups: List<SyncFollowup>,
) {
    /** Members derived from profile entities; data with an unknown user id gets a fallback member. */
    val members: List<MemberData>
        get() {
            val active = profiles.filter { it.id.isNotBlank() }.sortedBy { it.name }
            val ids = active.map { it.id }.toMutableSet()
            allMeds.map { it.userId }.filter { it !in ids }.distinct().forEach { ids += it }
            allFollowups.map { it.userId }.filter { it !in ids }.distinct().forEach { ids += it }
            allLogs.map { it.userId }.filter { it !in ids }.distinct().forEach { ids += it }
            if (ids.isEmpty()) ids += "default"
            return ids.map { id ->
                val p = active.firstOrNull { it.id == id }
                    ?: SyncProfile(id = id, name = if (id == "default") "长辈" else "成员", timezone = "Asia/Shanghai")
                val meds = allMeds.filter { it.userId == id }
                val medIds = meds.map { it.id }.toSet()
                val schedules = allSchedules.filter { it.medicationId in medIds }
                val scheduleIds = schedules.map { it.id }.toSet()
                MemberData(
                    elderId = elderId, userId = id, profile = p, shared = shared, meds = meds, schedules = schedules,
                    logs = allLogs.filter { it.userId == id && it.scheduleId in scheduleIds },
                    followups = allFollowups.filter { it.userId == id },
                )
            }.sortedBy { if (it.userId == "default") "" else it.displayName }
        }
}

class FamilyRepository(private val context: Context) {
    val identity = DeviceIdentity(context)
    private val prefs = context.applicationContext.getSharedPreferences("family_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    fun serverUrl(): String? = identity.baseUrl?.takeIf { it.isNotBlank() }
    fun api(): ApiClient = ApiClient(serverUrl() ?: "", identity)

    fun lastRefresh(elderId: String): Long = prefs.getLong("refresh_$elderId", 0L)

    var tokenMirror: String
        get() = ""
        set(_) {}

    /** Registers this family device against the given server (or the saved one). */
    fun ensureRegistered(baseUrl: String? = null): ApiClient {
        val url = (baseUrl ?: serverUrl())?.trim()?.trimEnd('/') ?: throw ApiException("NO_SERVER", "还没有设置后台地址，请先扫码绑定", 0)
        if (identity.baseUrl != url) {
            identity.clearRegistration()
            identity.saveServer(url)
        }
        val api = ApiClient(url, identity)
        if (identity.deviceId == null || identity.role != "family") {
            val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "家属设备" }
            identity.ensureRegistered(api, "family", model)
        }
        return api
    }

    suspend fun bind(baseUrl: String, code: String): RedeemResponse {
        val api = ensureRegistered(baseUrl)
        return api.redeem(code)
    }

    suspend fun getBindings(): List<BindingDto> {
        val api = ensureRegistered()
        val list = api.getBindings().bindings
        prefs.edit().putString("cached_bindings", json.encodeToString(kotlinx.serialization.builtins.ListSerializer(BindingDto.serializer()), list)).apply()
        return list
    }

    fun cachedBindings(): List<BindingDto> {
        val raw = prefs.getString("cached_bindings", null) ?: return emptyList()
        return runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(BindingDto.serializer()), raw) }.getOrDefault(emptyList())
    }

    suspend fun revoke(bindingId: String, elderId: String) {
        val api = ensureRegistered()
        api.revokeBinding(bindingId)
        clearCache(elderId)
    }

    fun evictElder(elderId: String) {
        clearCache(elderId)
    }

    private fun clearCache(elderId: String) {
        prefs.edit().remove(cacheKey(elderId)).remove("refresh_$elderId").apply()
    }

    private fun cacheKey(elderId: String) = "cache_$elderId"

    private fun loadCache(elderId: String): CachedElder? {
        val raw = prefs.getString(cacheKey(elderId), null) ?: return null
        return runCatching { json.decodeFromString(CachedElder.serializer(), raw) }.getOrNull()
    }

    private fun saveCache(c: CachedElder) {
        prefs.edit().putString(cacheKey(c.elderId), json.encodeToString(CachedElder.serializer(), c)).putLong("refresh_${c.elderId}", c.refreshedAt).apply()
    }

    fun cachedElder(elderId: String): ElderData? = loadCache(elderId)?.let { toElderData(it) }

    /**
     * Incrementally pulls changes for one elder (falling back to a full
     * snapshot on 410 or when no cache exists) and returns the merged data.
     * On network error the cached copy is returned so the family can still
     * read previously synced data offline.
     */
    suspend fun refreshElder(elderId: String): ElderData {
        val api = ensureRegistered()
        var cache = loadCache(elderId)
        try {
            // Older versions dropped profile objects from the mirror on incremental
            // refresh when share_profile was off. Rebuild from a full snapshot once
            // so existing installs recover every member name/avatar automatically.
            if (cache != null && cache.objects.none { it.entity == "profile" }) {
                cache = null
            }
            if (cache == null) {
                val snap = api.snapshot(elderId)
                cache = CachedElder(elderId, snap.latestSeq, snap.shared, snap.objects, System.currentTimeMillis())
            } else {
                var seq = cache.seq
                val merged = cache.objects.associateBy { it.entity + "|" + it.entityId }.toMutableMap()
                var shared = cache.shared
                val cachedShared = cache.shared
                var safety = 0
                while (safety++ < 50) {
                    val ch = try {
                        api.changes(elderId, seq)
                    } catch (e: ApiException) {
                        if (e.httpStatus == 410 || e.code == "CURSOR_EXPIRED" || e.code == "NOT_BOUND") {
                            if (e.code == "NOT_BOUND") throw e
                            val snap = api.snapshot(elderId)
                            merged.clear()
                            snap.objects.forEach { merged[it.entity + "|" + it.entityId] = it }
                            seq = snap.latestSeq
                            shared = snap.shared
                            break
                        }
                        throw e
                    }
                    if (ch.shared != cachedShared) {
                        // Sharing scope changed (including re-enabled): rebuild from a full snapshot.
                        val snap = api.snapshot(elderId)
                        merged.clear()
                        snap.objects.forEach { merged[it.entity + "|" + it.entityId] = it }
                        seq = snap.latestSeq
                        shared = snap.shared
                        break
                    }
                    shared = ch.shared
                    ch.items.forEach { item ->
                        val key = item.entity + "|" + item.entityId
                        if (item.deleted) merged.remove(key)
                        else merged[key] = SyncObjectDto(item.entity, item.entityId, item.version, false, item.payload)
                    }
                    seq = ch.nextSeq
                    // Apply sharing scope locally: drop data the elder no longer shares.
                    sharedScopeFilter(shared).let { allowed ->
                        merged.entries.removeAll { (_, v) -> v.entity !in allowed }
                    }
                    if (!ch.hasMore) break
                }
                cache = CachedElder(elderId, seq, shared, merged.values.toList(), System.currentTimeMillis())
            }
            saveCache(cache)
            return toElderData(cache)
        } catch (e: IOException) {
            return cache?.let { toElderData(it) } ?: throw e
        }
    }

    private fun sharedScopeFilter(s: ShareSettingsDto): Set<String> = buildSet {
        // Profile entities are ALWAYS delivered by the server (sensitive fields
        // are stripped server-side when share_profile is off) because they carry
        // the member display name/avatar needed to list every member on the
        // elder device. Never drop them from the local mirror.
        add("profile")
        if (s.shareMeds) addAll(listOf("medication", "medication_schedule", "medication_log"))
        if (s.shareFollowups) add("followup")
    }

    private fun toElderData(c: CachedElder): ElderData {
        fun objs(entity: String) = c.objects.filter { it.entity == entity && !it.deleted }
        val profiles = objs("profile").map { o ->
            val p = o.payload.obj()
            SyncProfile(
                id = o.entityId, name = p.str("name").ifBlank { p.str("nickname") }.ifBlank { "长辈" },
                avatar = p.str("avatar").ifBlank { "🧓" }, avatarColor = p.intOrNull("avatar_color") ?: 0,
                relation = p.str("relation"), birthYear = p.intOrNull("birth_year"),
                conditions = p.str("conditions"), allergies = p.str("allergies"),
                timezone = p.str("timezone").ifBlank { "Asia/Shanghai" },
            )
        }
        val meds = objs("medication").map { o ->
            val p = o.payload.obj()
            SyncMed(
                id = o.entityId, userId = p.str("user_id").ifBlank { "default" }, name = p.str("name"),
                dose = p.str("dose"), spec = p.str("spec"), mealRelation = p.str("meal_relation"),
                instruction = p.str("instruction"), stockQty = p.intOrNull("stock_qty"),
                dailyUse = p.doubleOrNull("daily_use"), refillThreshold = p.intOrNull("refill_threshold") ?: 7,
                active = p.bool("active"),
            )
        }.filter { it.active && it.name.isNotBlank() }.sortedBy { it.name }
        val medIds = meds.map { it.id }.toSet()
        val schedules = objs("medication_schedule").map { o ->
            val p = o.payload.obj()
            SyncSchedule(o.entityId, p.str("medication_id"), p.str("time_of_day"), p.bool("enabled"))
        }.filter { it.enabled && it.medicationId in medIds }.sortedBy { it.timeOfDay }
        val scheduleIds = schedules.map { it.id }.toSet()
        val logs = objs("medication_log").map { o ->
            val p = o.payload.obj()
            SyncLog(o.entityId, p.str("user_id").ifBlank { "default" }, p.str("schedule_id"), p.str("status"), p.str("local_date"), p.str("local_time"), p.longOrNull("acted_at") ?: 0L)
        }.filter { it.scheduleId in scheduleIds }
        val followups = objs("followup").map { o ->
            val p = o.payload.obj()
            SyncFollowup(o.entityId, p.str("user_id").ifBlank { "default" }, p.str("title"), p.str("dept"), p.str("hospital"), p.str("due_date"), p.str("note"), p.bool("done"), p.intOrNull("advance_days") ?: 3)
        }.sortedBy { it.dueDate }
        return ElderData(c.elderId, c.seq, c.shared, c.refreshedAt, profiles, meds, schedules, logs, followups)
    }
}

/** Client-side calculations on the read-only mirror (same rules as the elder app). */
object FamilyCalc {
    fun zone(data: MemberData): ZoneId = runCatching { ZoneId.of(data.profile?.timezone?.ifBlank { "Asia/Shanghai" } ?: "Asia/Shanghai") }.getOrDefault(ZoneId.systemDefault())

    fun todayDoses(data: MemberData, nowMillis: Long = System.currentTimeMillis(), graceHours: Int = 2): List<DayDose> {
        val zone = zone(data)
        val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val logs = data.logs.associateBy { it.id }
        return data.schedules.mapNotNull { s ->
            val med = data.med(s.medicationId) ?: return@mapNotNull null
            val time = runCatching { LocalTime.parse(s.timeOfDay) }.getOrNull() ?: return@mapNotNull null
            val planned = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
            val log = logs[data.logId(s.id, today.toString(), s.timeOfDay)]
            val status = when {
                log != null -> runCatching { DoseStatus.valueOf(log.status) }.getOrDefault(DoseStatus.TAKEN)
                nowMillis > planned + graceHours * 3600_000L -> DoseStatus.MISSED
                else -> DoseStatus.PENDING
            }
            DayDose(s, med, planned, status)
        }.sortedBy { it.plannedAt }
    }

    fun adherence(data: MemberData, days: Int, nowMillis: Long = System.currentTimeMillis()): Int? {
        val zone = zone(data)
        val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val logs = data.logs.associateBy { it.id }
        var total = 0
        var taken = 0
        for (d in 0 until days) {
            val date = today.minusDays(d.toLong()).toString()
            for (s in data.schedules) {
                val time = runCatching { LocalTime.parse(s.timeOfDay) }.getOrNull() ?: continue
                val planned = LocalDate.parse(date).atTime(time).atZone(zone).toInstant().toEpochMilli()
                if (planned > nowMillis) continue
                total++
                val log = logs[data.logId(s.id, date, s.timeOfDay)]
                if (log != null && (log.status == "TAKEN" || log.status == "LATE")) taken++
            }
        }
        return if (total == 0) null else taken * 100 / total
    }

    fun lowStock(data: MemberData): List<Pair<SyncMed, Int>> = data.meds.mapNotNull { m ->
        val qty = m.stockQty
        val daily = m.dailyUse
        if (qty != null && daily != null && daily > 0 && qty / daily < m.refillThreshold) m to (qty / daily).toInt() else null
    }

    fun upcomingFollowups(data: MemberData, zone: ZoneId, days: Long = 30): List<SyncFollowup> =
        try {
            val today = LocalDate.now(zone)
            data.followups.filter { !it.done }.filter {
                val d = runCatching { LocalDate.parse(it.dueDate) }.getOrNull() ?: return@filter false
                !d.isAfter(today.plusDays(days))
            }
        } catch (e: Exception) { emptyList() }

    fun formatTime(millis: Long, zone: ZoneId): String =
        java.time.Instant.ofEpochMilli(millis).atZone(zone).format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))

    /** Computes notifications that should be shown now; returns pairs of (unique key, title, text). */
    fun alertsFor(data: MemberData, nowMillis: Long = System.currentTimeMillis()): List<Triple<String, String, String>> {
        val name = data.displayName
        val zone = zone(data)
        val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val out = mutableListOf<Triple<String, String, String>>()
        val missed = todayDoses(data, nowMillis).filter { it.status == DoseStatus.MISSED }
        if (missed.isNotEmpty()) {
            val first = missed.first()
            out += Triple(
                "missed:${data.elderId}:${today}:${first.schedule.id}",
                "$name 今天有 ${missed.size} 次药可能漏服",
                "${first.schedule.timeOfDay} ${first.med.name}${if (first.med.dose.isNotBlank()) " ${first.med.dose}" else ""} 尚未打卡，记得关心一下。",
            )
        }
        data.followups.filter { !it.done }.forEach { f ->
            val d = runCatching { LocalDate.parse(f.dueDate) }.getOrNull() ?: return@forEach
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, d)
            val advance = data.followups.firstOrNull { it.id == f.id }?.advanceDays ?: 3
            if (days in 0..advance.toLong()) {
                out += Triple(
                    "followup:${data.elderId}:${f.id}:${f.dueDate}",
                    "$name 的复查快到了：${f.title}",
                    if (days == 0L) "就是今天（${f.dueDate}）" + if (f.dept.isNotBlank()) " · ${f.dept}" else "" else "还有 $days 天（${f.dueDate}）" + if (f.dept.isNotBlank()) " · ${f.dept}" else "",
                )
            }
        }
        lowStock(data).forEach { (m, days) ->
            out += Triple(
                "stock:${data.elderId}:${m.id}:${m.stockQty}",
                "$name 的药快吃完了：${m.name}",
                "剩余约 $days 天（余 ${m.stockQty}），可以提醒去开药。",
            )
        }
        return out
    }
}
