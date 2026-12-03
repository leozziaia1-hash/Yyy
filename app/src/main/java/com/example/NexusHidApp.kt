package com.example

import android.app.Application
import androidx.room.withTransaction
import com.example.bluetooth.BluetoothPeripheralEngine
import com.example.bluetooth.InstalledAppsProvider
import com.example.data.local.NexusDatabase
import com.example.data.local.UserPreferencesStore
import com.example.data.repository.PeripheralRepository
import com.example.pointer.ProfileOrchestrator
import com.example.service.PeripheralMonitorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(application: Application) {
    private val database = NexusDatabase.getInstance(application)
    private val preferencesStore = UserPreferencesStore(application)
    val repository = PeripheralRepository(
        dao = database.peripheralDao(),
        preferencesStore = preferencesStore,
        runInTransaction = { block -> database.withTransaction { block() } },
    )
    val bluetoothEngine = BluetoothPeripheralEngine(application, repository)
    val installedAppsProvider = InstalledAppsProvider(application)
    val profileOrchestrator = ProfileOrchestrator(application, repository)
}

class NexusHidApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        PeripheralMonitorService.ensureNotificationChannels(this)
        container = AppContainer(this)
        container.bluetoothEngine.startMonitoring()
        appScope.launch {
            container.repository.ensureDefaultsSeeded()
        }
    }
}
