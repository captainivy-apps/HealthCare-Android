package com.healthcare.elder.ui

import android.app.Application
import android.net.Uri
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.healthcare.core.content.ContentPack
import com.healthcare.core.network.ApiClient
import com.healthcare.core.network.ApiException
import com.healthcare.core.network.BindCodeResponse
import com.healthcare.core.network.BindingDto
import com.healthcare.core.network.ShareSettingsDto
import com.healthcare.elder.HealthApp
import com.healthcare.elder.data.BackupManager
import com.healthcare.elder.data.FollowupEntity
import com.healthcare.elder.data.MedicationEntity
import com.healthcare.elder.data.ProfileEntity
import com.healthcare.elder.data.ReportEntity
import com.healthcare.elder.data.ScheduleEntity
import com.healthcare.elder.data.SummaryExporter
import com.healthcare.elder.data.TimeFmt
import com.healthcare.elder.reminder.ReminderReceiver
import com.healthcare.elder.sync.SyncEngine
import com.healthcare.elder.sync.SyncScheduler
import com.healthcare.elder.util.ParsedOcr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.time.LocalDate

enum class DoseStatus(val label: String) {
    PENDING("待服用"), TAKEN("已服用"), LATE("延迟服用"), SKIPPED("已跳过"), MISSED("可能漏服"),
}

data class TodayDose(
    val userId: String,
    val schedule: ScheduleEntity,
    val medication: MedicationEntity,
    val plannedAt: Long,
    val status: DoseStatus,
    val logStatus: String? = null,
)

data class ShareState(
    val enabled: Boolean = false,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val bindCode: BindCodeResponse? = null,
    val bindings: List<BindingDto> = emptyList(),
    val settings: ShareSettingsDto = ShareSettingsDto(),
    val error: String? = null,
    val notice: String? = null,
)

data class UiState(
    val loaded: Boolean = false,
    val profiles: List<ProfileEntity> = emptyList(),
    val activeUserId: String = "",
    val activeProfile: ProfileEntity? = null,
    val today: List<TodayDose> = emptyList(),
    val meds: List<MedicationEntity> = emptyList(),
    val schedules: List<ScheduleEntity> = emptyList(),
    val followups: List<FollowupEntity> = emptyList(),
    val reports: List<ReportEntity> = emptyList(),
    val content: ContentPack = ContentPack(com.healthcare.core.content.ContentMeta()),
    val adherence7: Int? = null,
    val adherence30: Int? = null,
    val lowStock: List<MedicationEntity> = emptyList(),
)

private data class UserData(
    val meds: List<MedicationEntity> = emptyList(),
    val schedules: List<ScheduleEntity> = emptyList(),
    val logs: List<com.healthcare.elder.data.MedicationLogEntity> = emptyList(),
    val followups: List<FollowupEntity> = emptyList(),
    val reports: List<ReportEntity> = emptyList(),
)

class ElderViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as HealthApp).container
    private val repo = container.repository
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val fontScale = MutableStateFlow(repo.fontScale)
    val serverUrl = MutableStateFlow(repo.serverUrl)
    val syncText = MutableStateFlow("")
    val share = MutableStateFlow(ShareState(enabled = repo.shareEnabled))
    val ocrResult = MutableStateFlow<ParsedOcr?>(null)
    val message = MutableStateFlow<String?>(null)
    private val activeUser = MutableStateFlow(repo.activeUserId)
    private val profilesFlow = MutableStateFlow<List<ProfileEntity>>(emptyList())

    private val ticker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }

    private val userData = activeUser.flatMapLatest { uid ->
        if (uid.isBlank()) flowOf(UserData())
        else {
            val core = combine(repo.medications(uid), repo.schedules, repo.allLogs) { m, s, l -> Triple(m, s, l) }
            val rest = combine(repo.followups(uid), repo.reports(uid), ticker) { f, r, _ -> f to r }
            combine(core, rest) { (meds, allSchedules, allLogs), (followups, reports) ->
                val medIds = meds.map { it.id }.toSet()
                val scheduleIds = allSchedules.filter { it.medicationId in medIds }.map { it.id }.toSet()
                UserData(
                    meds = meds,
                    schedules = allSchedules.filter { it.medicationId in medIds },
                    logs = allLogs.filter { it.userId == uid && it.scheduleId in scheduleIds },
                    followups = followups,
                    reports = reports,
                )
            }
        }
    }

    val ui: StateFlow<UiState> = combine(userData, profilesFlow, activeUser) { data, profiles, uid ->
        val content = container.content
        val now = System.currentTimeMillis()
        val todayStr = LocalDate.now().toString()
        val graceMs = repo.graceHours * 3600_000L
        val medsById = data.meds.associateBy { it.id }
        val logsById = data.logs.associateBy { it.id }
        val today = data.schedules.filter { it.enabled && !it.deleted }.mapNotNull { s ->
            val med = medsById[s.medicationId] ?: return@mapNotNull null
            if (todayStr < med.startDate.ifBlank { "0000-00-00" }) return@mapNotNull null
            if (med.endDate.isNotBlank() && todayStr > med.endDate) return@mapNotNull null
            val planned = TimeFmt.plannedAt(todayStr, s.timeOfDay)
            val log = logsById[repo.logId(s.id, todayStr, s.timeOfDay)]
            val status = when {
                log != null -> runCatching { DoseStatus.valueOf(log.status) }.getOrDefault(DoseStatus.TAKEN)
                now > planned + graceMs -> DoseStatus.MISSED
                else -> DoseStatus.PENDING
            }
            TodayDose(med.userId, s, med, planned, status, log?.status)
        }.sortedBy { it.plannedAt }

        fun adherence(days: Int): Int? {
            var total = 0
            var taken = 0
            for (d in 0 until days) {
                val date = LocalDate.now().minusDays(d.toLong()).toString()
                for (s in data.schedules) {
                    if (!s.enabled) continue
                    val med = medsById[s.medicationId] ?: continue
                    if (med.startDate.isNotBlank() && date < med.startDate) continue
                    if (med.endDate.isNotBlank() && date > med.endDate) continue
                    val planned = TimeFmt.plannedAt(date, s.timeOfDay)
                    if (planned > now) continue
                    total++
                    val log = logsById[repo.logId(s.id, date, s.timeOfDay)]
                    if (log != null && (log.status == "TAKEN" || log.status == "LATE")) taken++
                }
            }
            return if (total == 0) null else taken * 100 / total
        }

        val lowStock = data.meds.filter { m ->
            val qty = m.stockQty
            val daily = m.dailyUse
            qty != null && daily != null && daily > 0 && qty / daily < m.refillThreshold
        }
        UiState(
            loaded = true, profiles = profiles, activeUserId = uid,
            activeProfile = profiles.firstOrNull { it.id == uid } ?: profiles.firstOrNull(),
            today = today, meds = data.meds, schedules = data.schedules, followups = data.followups, reports = data.reports,
            content = content, adherence7 = adherence(7), adherence30 = adherence(30), lowStock = lowStock,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    init {
        updateSyncText()
        viewModelScope.launch {
            val list = repo.ensureProfiles()
            profilesFlow.value = list
            activeUser.value = repo.activeUserId
        }
        viewModelScope.launch {
            repo.profiles.collect { list ->
                profilesFlow.value = list
                if (list.isNotEmpty() && list.none { it.id == activeUser.value }) {
                    switchUser(list.first().id)
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(20_000)
                updateSyncText()
            }
        }
        if (repo.shareEnabled) refreshSharing()
    }

    private fun updateSyncText() {
        syncText.value = when {
            !repo.shareEnabled -> ""
            repo.lastSyncAt > 0 -> "家属数据已于 ${TimeFmt.dateTimeText(repo.lastSyncAt)} 同步"
            repo.lastSyncMessage.isNotBlank() -> repo.lastSyncMessage
            else -> "尚未同步"
        }
    }

    private fun friendly(e: Throwable): String = when (e) {
        is ApiException -> e.message
        is IOException -> "网络不可用，请检查网络后重试"
        else -> e.message?.takeIf { it.isNotBlank() } ?: "操作失败（${e.javaClass.simpleName}），请稍后重试"
    }

    fun setFontScale(scale: Float) {
        repo.fontScale = scale
        fontScale.value = scale
    }

    fun setGraceHours(hours: Int) { repo.graceHours = hours }

    /** Saves the backend base URL configured in "我的 → 服务器地址". No URL is hardcoded in the app. */
    fun setServerUrl(raw: String) {
        val url = raw.trim().trimEnd('/')
        if (url.isNotEmpty() && !url.startsWith("https://") && !url.startsWith("http://")) {
            message.value = "服务器地址需以 http:// 或 https:// 开头"
            return
        }
        if (repo.shareEnabled && repo.serverUrl.isNotBlank()) {
            message.value = "请先关闭家属查看，再修改服务器地址"
            return
        }
        repo.serverUrl = url
        container.identity.saveServer(url)
        container.identity.clearRegistration()
        repo.cachedSettingsJson = ""
        serverUrl.value = url
        share.value = ShareState(enabled = false)
        message.value = if (url.isEmpty()) "已清空服务器地址" else "服务器地址已保存：$url"
    }

    // ---- profiles (multi-user) ----
    fun switchUser(userId: String) {
        repo.activeUserId = userId
        activeUser.value = userId
    }

    fun addMember(name: String, avatar: String, color: Int, relation: String, birthYear: Int? = null, onDone: (String) -> Unit = {}) {
        viewModelScope.launch {
            val id = repo.addProfile(name, avatar, color, relation, birthYear)
            profilesFlow.value = repo.ensureProfiles()
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
            withContext(Dispatchers.Main) { onDone(id) }
        }
    }

    /** Changes the avatar emoji / background colour of the currently selected member. */
    fun updateMemberAvatar(avatar: String, color: Int) {
        val uid = activeUser.value
        if (uid.isBlank()) return
        viewModelScope.launch {
            repo.saveProfile(uid) { it.copy(avatar = avatar, avatarColor = color) }
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
        }
    }

    fun saveProfile(nickname: String, birthYear: Int?, sex: String, allergies: String, conditions: Set<String>) {
        val uid = activeUser.value
        if (uid.isBlank()) return
        viewModelScope.launch {
            repo.saveProfile(uid) {
                it.copy(name = nickname.ifBlank { it.name }, birthYear = birthYear, sex = sex, allergies = allergies, conditionsCsv = conditions.joinToString(","))
            }
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
        }
    }

    fun toggleCondition(code: String, current: Set<String>) {
        val p = ui.value.activeProfile
        saveProfile(p?.name.orEmpty(), p?.birthYear, p?.sex.orEmpty(), p?.allergies.orEmpty(), if (code in current) current - code else current + code)
    }

    fun deleteMember(userId: String) {
        viewModelScope.launch {
            val remaining = profilesFlow.value.filter { it.id != userId }
            if (remaining.isEmpty()) {
                message.value = "至少保留一位家庭成员"
                return@launch
            }
            repo.deleteProfile(userId)
            container.scheduler.rescheduleAll()
            if (repo.activeUserId != activeUser.value) activeUser.value = repo.activeUserId
            SyncScheduler.requestSync(getApplication())
            message.value = "已删除该成员及其记录"
            updateSyncText()
        }
    }

    // ---- medications ----
    fun addMedication(
        name: String, genericName: String, spec: String, dose: String, mealRelation: String,
        instruction: String, times: List<String>, startDate: String, endDate: String,
        stockQty: Int?, dailyUse: Double?, refillThreshold: Int, note: String, onDone: () -> Unit,
    ) {
        val uid = activeUser.value
        viewModelScope.launch {
            if (uid.isBlank()) return@launch
            repo.addMedication(uid, name, genericName, spec, dose, mealRelation, instruction, times, startDate, endDate, stockQty, dailyUse, refillThreshold, note)
            container.scheduler.rescheduleAll()
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun deleteMedication(med: MedicationEntity) {
        viewModelScope.launch {
            repo.deleteMedication(med)
            container.scheduler.rescheduleAll()
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
        }
    }

    // ---- logs ----
    fun takeDose(dose: TodayDose) {
        viewModelScope.launch {
            val date = TimeFmt.dateOf(dose.plannedAt).toString()
            val status = if (System.currentTimeMillis() - dose.plannedAt > 30 * 60_000L) "LATE" else "TAKEN"
            repo.recordLog(dose.userId, dose.schedule.id, dose.medication.id, date, dose.schedule.timeOfDay, dose.plannedAt, status)
            NotificationManagerCompat.from(getApplication()).cancel(ReminderReceiver.notificationId(dose.schedule.id, dose.plannedAt))
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
        }
    }

    fun skipDose(dose: TodayDose) {
        viewModelScope.launch {
            val date = TimeFmt.dateOf(dose.plannedAt).toString()
            repo.recordLog(dose.userId, dose.schedule.id, dose.medication.id, date, dose.schedule.timeOfDay, dose.plannedAt, "SKIPPED")
            NotificationManagerCompat.from(getApplication()).cancel(ReminderReceiver.notificationId(dose.schedule.id, dose.plannedAt))
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
        }
    }

    // ---- followups ----
    fun addFollowup(title: String, hospital: String, dept: String, dueDate: String, advanceDays: Int, note: String, onDone: () -> Unit) {
        val uid = activeUser.value
        viewModelScope.launch {
            if (uid.isBlank()) return@launch
            repo.addFollowup(uid, title, hospital, dept, dueDate, advanceDays, note)
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun toggleFollowup(f: FollowupEntity) {
        viewModelScope.launch {
            repo.toggleFollowupDone(f)
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
        }
    }

    fun deleteFollowup(f: FollowupEntity) {
        viewModelScope.launch {
            repo.deleteFollowup(f)
            SyncScheduler.requestSync(getApplication())
            updateSyncText()
        }
    }

    // ---- reports ----
    fun addReport(title: String, examDate: String, hospital: String, note: String, photoUri: Uri?, onDone: () -> Unit) {
        val uid = activeUser.value
        viewModelScope.launch {
            if (uid.isBlank()) return@launch
            repo.addReport(uid, title, examDate, hospital, note, photoUri)
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun deleteReport(report: ReportEntity) {
        viewModelScope.launch { repo.deleteReport(report) }
    }

    // ---- summary export & encrypted backup ----
    fun exportSummary(onReady: (File) -> Unit, onError: (String) -> Unit = { message.value = it }) {
        val uid = activeUser.value
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val profile = repo.db.profileDao().getById(uid) ?: error("未找到当前成员")
                    val allMeds = repo.db.medicationDao().getAll().filter { it.userId == uid && !it.deleted && it.active }
                    val medIds = allMeds.map { it.id }.toSet()
                    val schedules = repo.db.scheduleDao().getAll().filter { it.medicationId in medIds && !it.deleted && it.enabled }
                    val logs = repo.db.logDao().getAll().filter { it.userId == uid && !it.deleted }
                    val followups = repo.db.followupDao().getAll().filter { it.userId == uid && !it.deleted }
                    val reports = repo.db.reportDao().getAll().filter { it.userId == uid && !it.deleted }
                    val names = container.content.conditions.associate { it.code to it.name }
                    SummaryExporter.exportPdf(getApplication(), profile, allMeds, schedules, logs, followups, reports, names)
                }
                withContext(Dispatchers.Main) { onReady(file) }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { onError(e.message ?: "导出失败") }
            }
        }
    }

    fun exportBackup(uri: Uri, passphrase: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    BackupManager(getApplication(), repo.db).exportTo(uri, passphrase)
                    repo.lastBackupAt = System.currentTimeMillis()
                }
                withContext(Dispatchers.Main) { onResult(true, "加密备份已保存。请牢记密码，忘记密码无法恢复。") }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { onResult(false, e.message ?: "备份失败") }
            }
        }
    }

    fun importBackup(uri: Uri, passphrase: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            try {
                val payload = withContext(Dispatchers.IO) {
                    val p = BackupManager(getApplication(), repo.db).importFrom(uri, passphrase)
                    repo.activeUserId = ""
                    repo.ensureProfiles()
                    p
                }
                container.scheduler.rescheduleAll()
                profilesFlow.value = repo.ensureProfiles()
                activeUser.value = repo.activeUserId
                SyncScheduler.requestSync(getApplication())
                updateSyncText()
                withContext(Dispatchers.Main) {
                    onResult(true, "已恢复 ${payload.profiles.size} 位成员、${payload.medications.size} 种药、${payload.logs.size} 条服药记录。")
                }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { onResult(false, e.message ?: "恢复失败") }
            }
        }
    }

    // ---- OCR ----
    fun setOcrResult(result: ParsedOcr?) { ocrResult.value = result }
    fun consumeOcrResult(): ParsedOcr? { val r = ocrResult.value; ocrResult.value = null; return r }
    fun consumeMessage() { message.value = null }

    // ---- sharing (device level, all members) ----
    fun refreshBindings() { refreshSharing() }

    private fun initialSettings(): ShareSettingsDto =
        repo.cachedSettingsJson.takeIf { it.isNotBlank() }?.let {
            runCatching { json.decodeFromString(ShareSettingsDto.serializer(), it) }.getOrNull()
        } ?: ShareSettingsDto()

    private fun currentApiOrNull(): ApiClient? {
        val u = repo.serverUrl.trim().trimEnd('/')
        if (!u.startsWith("https://") && !u.startsWith("http://")) return null
        return container.api()
    }

    private fun refreshSharing() {
        if (!repo.shareEnabled) return
        viewModelScope.launch {
            share.value = share.value.copy(loading = true, error = null)
            try {
                val pair = withContext(Dispatchers.IO) {
                    val api = currentApiOrNull() ?: throw ApiException("NO_SERVER", "请先在“我的”中设置服务器地址", 0)
                    if (container.identity.deviceId == null || container.identity.role != "elder" || container.identity.baseUrl != api.baseUrl) {
                        container.identity.ensureRegistered(api, "elder", "长辈设备")
                    }
                    val s = api.getShareSettings()
                    val b = api.getBindings().bindings
                    s to b
                }
                repo.cachedSettingsJson = json.encodeToString(ShareSettingsDto.serializer(), pair.first)
                share.value = share.value.copy(loading = false, bindings = pair.second, settings = pair.first, enabled = true)
            } catch (e: Throwable) {
                share.value = share.value.copy(loading = false, error = friendly(e), settings = initialSettings())
            }
        }
    }

    fun enableSharing() {
        viewModelScope.launch {
            if (currentApiOrNull() == null) {
                share.value = share.value.copy(enabled = false, busy = false, error = "请先在“我的”中设置服务器地址")
                return@launch
            }
            share.value = share.value.copy(busy = true, error = null, notice = null)
            try {
                val settings = initialSettings()
                val (saved, bindings) = withContext(Dispatchers.IO) {
                    val api = currentApiOrNull() ?: throw ApiException("NO_SERVER", "请先在“我的”中设置服务器地址", 0)
                    repo.shareEnabled = true
                    container.identity.ensureRegistered(api, "elder", "长辈设备")
                    val s = api.putShareSettings(settings)
                    val b = api.getBindings().bindings
                    s to b
                }
                repo.cachedSettingsJson = json.encodeToString(ShareSettingsDto.serializer(), saved)
                share.value = share.value.copy(enabled = true, busy = false, settings = saved, bindings = bindings, error = null)
                SyncScheduler.enablePeriodic(getApplication())
                val r = withContext(Dispatchers.IO) { SyncEngine.sync(getApplication()) }
                share.value = share.value.copy(notice = if (r.success) "已开启，可生成二维码邀请家属" else r.message)
                updateSyncText()
            } catch (e: Throwable) {
                repo.shareEnabled = false
                share.value = share.value.copy(enabled = false, busy = false, error = friendly(e))
                updateSyncText()
            }
        }
    }

    fun disableSharing() {
        viewModelScope.launch {
            share.value = share.value.copy(busy = true, error = null, notice = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    currentApiOrNull()?.deleteElderData()
                }
            }
            repo.shareEnabled = false
            repo.cachedSettingsJson = ""
            SyncScheduler.disablePeriodic(getApplication())
            share.value = ShareState(enabled = false, notice = "已关闭家属查看，云端数据已删除，所有家属已解绑")
            updateSyncText()
        }
    }

    fun generateBindCode() {
        viewModelScope.launch {
            if (currentApiOrNull() == null) {
                share.value = share.value.copy(busy = false, error = "请先在“我的”中设置服务器地址")
                return@launch
            }
            share.value = share.value.copy(busy = true, error = null, notice = null)
            try {
                val code = withContext(Dispatchers.IO) { container.api().createBindCode() }
                val bindings = runCatching { withContext(Dispatchers.IO) { container.api().getBindings().bindings } }.getOrDefault(share.value.bindings)
                share.value = share.value.copy(busy = false, bindCode = code, bindings = bindings)
            } catch (e: Throwable) {
                share.value = share.value.copy(busy = false, error = friendly(e))
            }
        }
    }

    fun updateShareSettings(newSettings: ShareSettingsDto) {
        viewModelScope.launch {
            if (currentApiOrNull() == null) {
                share.value = share.value.copy(busy = false, error = "请先在“我的”中设置服务器地址")
                return@launch
            }
            share.value = share.value.copy(busy = true, error = null, notice = null)
            try {
                val saved = withContext(Dispatchers.IO) { container.api().putShareSettings(newSettings.copy(updatedAt = 0)) }
                repo.cachedSettingsJson = json.encodeToString(ShareSettingsDto.serializer(), saved)
                share.value = share.value.copy(busy = false, settings = saved, notice = "共享范围已更新")
                SyncScheduler.requestSync(getApplication())
            } catch (e: Throwable) {
                share.value = share.value.copy(busy = false, error = friendly(e))
            }
        }
    }

    fun revokeBinding(id: String) {
        viewModelScope.launch {
            share.value = share.value.copy(busy = true, error = null, notice = null)
            try {
                val bindings = withContext(Dispatchers.IO) {
                    val api = container.api()
                    api.revokeBinding(id)
                    api.getBindings().bindings
                }
                share.value = share.value.copy(busy = false, bindings = bindings, notice = "已解除该家属的绑定")
            } catch (e: Throwable) {
                share.value = share.value.copy(busy = false, error = friendly(e))
            }
        }
    }

    fun confirmBinding(id: String, approve: Boolean) {
        viewModelScope.launch {
            share.value = share.value.copy(busy = true, error = null, notice = null)
            try {
                val bindings = withContext(Dispatchers.IO) {
                    val api = container.api()
                    api.confirmBinding(id, approve)
                    api.getBindings().bindings
                }
                share.value = share.value.copy(busy = false, bindings = bindings, notice = if (approve) "已允许家属查看" else "已拒绝该绑定请求")
            } catch (e: Throwable) {
                share.value = share.value.copy(busy = false, error = friendly(e))
            }
        }
    }

    fun deleteCloudData() {
        viewModelScope.launch {
            share.value = share.value.copy(busy = true, error = null, notice = null)
            try {
                withContext(Dispatchers.IO) { container.api().deleteElderData() }
                repo.shareEnabled = false
                repo.cachedSettingsJson = ""
                SyncScheduler.disablePeriodic(getApplication())
                share.value = ShareState(enabled = false, notice = "云端数据已清空，所有家属已解绑，家属查看已关闭")
                updateSyncText()
            } catch (e: Throwable) {
                share.value = share.value.copy(busy = false, error = friendly(e))
            }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { SyncEngine.sync(getApplication()) }
            updateSyncText()
            if (!r.success) share.value = share.value.copy(error = r.message)
            else if (repo.shareEnabled) refreshSharing()
        }
    }

    companion object {
        fun factory(app: Application) = viewModelFactory {
            initializer { ElderViewModel(app) }
        }
    }
}
