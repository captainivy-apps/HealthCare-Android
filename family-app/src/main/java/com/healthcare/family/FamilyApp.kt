package com.healthcare.family

import android.app.Application
import com.healthcare.family.data.FamilyRepository
import com.healthcare.family.sync.createFamilyNotificationChannel

class FamilyApp : Application() {
    lateinit var repository: FamilyRepository
        private set

    override fun onCreate() {
        super.onCreate()
        createFamilyNotificationChannel(this)
        repository = FamilyRepository(this)
    }
}
