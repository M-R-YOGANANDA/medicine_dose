package com.smartdosing.app

import android.app.Application
import com.smartdosing.app.data.local.db.SmartDosingDatabase
import com.smartdosing.app.data.local.preferences.AppPreferencesDataStore
import com.smartdosing.app.device.manager.DeviceConnectionManager
import com.smartdosing.app.device.repository.DeviceConfigurationRepository
import com.smartdosing.app.device.repository.DeviceErrorRepository
import com.smartdosing.app.device.repository.DeviceLogRepository
import com.smartdosing.app.device.repository.DeviceStatusRepository
import com.smartdosing.app.device.repository.Esp8266Repository
import com.smartdosing.app.device.repository.RealEsp8266Repository
import com.smartdosing.app.domain.export.LogExporter
import com.smartdosing.app.domain.notification.DosingNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(application: Application) {

    val database: SmartDosingDatabase = SmartDosingDatabase.build(application)
    val preferencesDataStore = AppPreferencesDataStore(application)

    val espRepository: Esp8266Repository = RealEsp8266Repository()

    val errorRepository = DeviceErrorRepository(
        errorDao = database.errorRecordDao()
    )

    val logRepository = DeviceLogRepository(
        logDao = database.operationLogDao(),
        connectionDao = database.deviceConnectionConfigDao(),
        espRepository = espRepository
    )

    val connectionManager = DeviceConnectionManager(
        connectionDao = database.deviceConnectionConfigDao(),
        espRepository = espRepository,
        errorRepository = errorRepository,
        logRepository = logRepository
    )

    val configurationRepository = DeviceConfigurationRepository(
        tankDao = database.confirmedTankConfigDao(),
        medicineDao = database.confirmedMedicineConfigDao(),
        calibrationDao = database.confirmedPumpCalibrationDao(),
        autoDosingDao = database.confirmedAutoDosingConfigDao(),
        pendingDao = database.pendingLocalSettingsDao(),
        syncDao = database.synchronizationRecordDao(),
        connectionManager = connectionManager,
        espRepository = espRepository,
        errorRepository = errorRepository,
        logRepository = logRepository
    )

    val statusRepository = DeviceStatusRepository(
        connectionManager = connectionManager,
        connectionDao = database.deviceConnectionConfigDao(),
        espRepository = espRepository,
        configurationRepository = configurationRepository,
        errorRepository = errorRepository,
        logRepository = logRepository,
        preferencesDataStore = preferencesDataStore
    )

    val notificationManager = DosingNotificationManager(
        context = application,
        preferencesDataStore = preferencesDataStore
    )

    val logExporter = LogExporter(application)
}

class SmartDosingApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notificationManager.ensureChannelsCreated()
        container.notificationManager.schedulePeriodicDeviceCheck()
        container.statusRepository.attachLifecycleObserver()

        // Automatically attempt connection using last saved ESP8266 details on launch
        appScope.launch {
            container.connectionManager.autoConnectOnStartup { _, statusPayload ->
                container.statusRepository.onVerifiedConnected(statusPayload)
            }
        }
    }
}
