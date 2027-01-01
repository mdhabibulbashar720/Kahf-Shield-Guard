package com.example

import android.app.Application
import com.example.data.ShieldPreferences
import com.example.data.ShieldRepository
import com.example.data.VeilShieldDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VeilShieldApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: ShieldRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val database = VeilShieldDatabase.getInstance(this)
        val preferences = ShieldPreferences(this)
        repository = ShieldRepository(database.shieldDao(), preferences)
        appScope.launch {
            repository.seedDefaultAppProfiles()
        }
    }
}
