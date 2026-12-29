package com.healthcare.elder

import android.app.Application
import com.healthcare.core.content.ContentPack
import com.healthcare.core.network.ApiClient
import com.healthcare.core.network.DeviceIdentity
import com.healthcare.elder.data.AppDatabase
import com.healthcare.elder.data.ElderRepository
import com.healthcare.elder.reminder.ReminderScheduler
import com.healthcare.elder.reminder.createNotificationChannels
import com.healthcare.elder.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

class AppContainer(app: Application) {
    val db: AppDatabase = AppDatabase.create(app)
    val repository = ElderRepository(app, db)
    val identity = DeviceIdentity(app)
    fun api(): ApiClient = ApiClient(repository.serverUrl.trim().trimEnd('/'), identity)
    val scheduler = ReminderScheduler(app, db)
    val content: ContentPack by lazy {
        val raw = app.assets.open("content.json").buffered().reader(Charsets.UTF_8).use { it.readText() }
        Json { ignoreUnknownKeys = true }.decodeFromString(ContentPack.serializer(), raw)
    }
}

class HealthApp : Application() {
    lateinit var container: AppContainer
        private set
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels(this)
        container = AppContainer(this)
        appScope.launch {
            container.repository.ensureProfiles()
            container.scheduler.rescheduleAll()
            if (container.repository.shareEnabled) {
                SyncScheduler.enablePeriodic(this@HealthApp)
                SyncScheduler.requestSync(this@HealthApp)
            }
        }
    }
}
