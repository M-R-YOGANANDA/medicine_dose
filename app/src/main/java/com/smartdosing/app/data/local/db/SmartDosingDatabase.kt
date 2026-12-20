package com.smartdosing.app.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smartdosing.app.data.model.ErrorSeverity
import com.smartdosing.app.data.model.ErrorStatus
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogResultStatus
import com.smartdosing.app.data.model.LogSource
import com.smartdosing.app.data.model.NotificationCategory
import com.smartdosing.app.data.model.PumpCalibrationStatus
import com.smartdosing.app.data.model.SyncStatus
import com.smartdosing.app.data.model.TankShape
import com.smartdosing.app.data.model.WifiConnectionMethod

class DatabaseConverters {
    @TypeConverter fun fromTankShape(v: TankShape?): String? = v?.name
    @TypeConverter fun toTankShape(v: String?): TankShape? = v?.let { runCatching { TankShape.valueOf(it) }.getOrNull() }

    @TypeConverter fun fromWifiMethod(v: WifiConnectionMethod): String = v.name
    @TypeConverter fun toWifiMethod(v: String): WifiConnectionMethod = WifiConnectionMethod.valueOf(v)

    @TypeConverter fun fromSyncStatus(v: SyncStatus): String = v.name
    @TypeConverter fun toSyncStatus(v: String): SyncStatus = SyncStatus.valueOf(v)

    @TypeConverter fun fromPumpCalibrationStatus(v: PumpCalibrationStatus): String = v.name
    @TypeConverter fun toPumpCalibrationStatus(v: String): PumpCalibrationStatus = PumpCalibrationStatus.valueOf(v)

    @TypeConverter fun fromErrorStatus(v: ErrorStatus): String = v.name
    @TypeConverter fun toErrorStatus(v: String): ErrorStatus = ErrorStatus.valueOf(v)

    @TypeConverter fun fromErrorSeverity(v: ErrorSeverity): String = v.name
    @TypeConverter fun toErrorSeverity(v: String): ErrorSeverity = ErrorSeverity.valueOf(v)

    @TypeConverter fun fromNotificationCategory(v: NotificationCategory): String = v.name
    @TypeConverter fun toNotificationCategory(v: String): NotificationCategory = NotificationCategory.valueOf(v)

    @TypeConverter fun fromLogSource(v: LogSource): String = v.name
    @TypeConverter fun toLogSource(v: String): LogSource = LogSource.valueOf(v)

    @TypeConverter fun fromLogCategory(v: LogCategory): String = v.name
    @TypeConverter fun toLogCategory(v: String): LogCategory = LogCategory.valueOf(v)

    @TypeConverter fun fromLogResultStatus(v: LogResultStatus): String = v.name
    @TypeConverter fun toLogResultStatus(v: String): LogResultStatus = LogResultStatus.valueOf(v)
}

@Database(
    entities = [
        DeviceConnectionConfigEntity::class,
        ConfirmedTankConfigEntity::class,
        ConfirmedMedicineConfigEntity::class,
        ConfirmedPumpCalibrationEntity::class,
        ConfirmedAutoDosingConfigEntity::class,
        PendingLocalSettingsEntity::class,
        OperationLogEntity::class,
        ErrorRecordEntity::class,
        SynchronizationRecordEntity::class
    ],
    version = 3,
    exportSchema = true
)
@TypeConverters(DatabaseConverters::class)
abstract class SmartDosingDatabase : RoomDatabase() {

    abstract fun deviceConnectionConfigDao(): DeviceConnectionConfigDao
    abstract fun confirmedTankConfigDao(): ConfirmedTankConfigDao
    abstract fun confirmedMedicineConfigDao(): ConfirmedMedicineConfigDao
    abstract fun confirmedPumpCalibrationDao(): ConfirmedPumpCalibrationDao
    abstract fun confirmedAutoDosingConfigDao(): ConfirmedAutoDosingConfigDao
    abstract fun pendingLocalSettingsDao(): PendingLocalSettingsDao
    abstract fun operationLogDao(): OperationLogDao
    abstract fun errorRecordDao(): ErrorRecordDao
    abstract fun synchronizationRecordDao(): SynchronizationRecordDao

    companion object {
        const val DATABASE_NAME = "smart_dosing_system.db"

        /**
         * Migrates legacy simulation-era tables to clean real-hardware-only schemas
         * without carrying over simulated logs/errors or unverified sample defaults.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS device_connection_config (
                        id INTEGER NOT NULL PRIMARY KEY,
                        deviceId TEXT,
                        ipAddress TEXT NOT NULL,
                        port INTEGER NOT NULL,
                        username TEXT NOT NULL,
                        encryptedPassword TEXT,
                        connectionMethod TEXT NOT NULL,
                        routerIpAddress TEXT NOT NULL,
                        hotspotIpAddress TEXT NOT NULL,
                        firmwareVersion TEXT,
                        sdCardMounted INTEGER,
                        lastConnectedEpochMs INTEGER,
                        lastSuccessfulSyncEpochMs INTEGER,
                        lastLogSyncEpochMs INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS confirmed_tank_config (
                        id INTEGER NOT NULL PRIMARY KEY,
                        tankShape TEXT,
                        tankHeightCm REAL,
                        tankRadiusCm REAL,
                        tankSideLengthCm REAL,
                        sensorReferenceDistanceCm REAL,
                        sensorReferenceVerified INTEGER NOT NULL,
                        calculatedCapacityLiters REAL,
                        syncStatus TEXT NOT NULL,
                        lastVerifiedEpochMs INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS confirmed_medicine_config (
                        id INTEGER NOT NULL PRIMARY KEY,
                        dosageMlPerLiter REAL,
                        storageCapacityMl REAL,
                        estimatedRemainingMl REAL,
                        totalConsumedMl REAL,
                        syncStatus TEXT NOT NULL,
                        lastVerifiedEpochMs INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS confirmed_pump_calibration (
                        id INTEGER NOT NULL PRIMARY KEY,
                        testDurationSeconds INTEGER,
                        measuredQuantityMl REAL,
                        estimatedFlowRateMlPerSec REAL,
                        calibrationStatus TEXT NOT NULL,
                        lastCalibratedEpochMs INTEGER,
                        syncStatus TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS confirmed_auto_dosing_config (
                        id INTEGER NOT NULL PRIMARY KEY,
                        enabled INTEGER NOT NULL,
                        measurementIntervalMinutes INTEGER,
                        lastDosingEpochMs INTEGER,
                        nextScheduledMeasurementEpochMs INTEGER,
                        syncStatus TEXT NOT NULL,
                        lastVerifiedEpochMs INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_local_settings (
                        id INTEGER NOT NULL PRIMARY KEY,
                        hasPendingTank INTEGER NOT NULL,
                        pendingTankShape TEXT,
                        pendingHeightCm REAL,
                        pendingRadiusCm REAL,
                        pendingSideLengthCm REAL,
                        pendingReferenceCm REAL,
                        tankSyncError TEXT,
                        hasPendingMedicine INTEGER NOT NULL,
                        pendingDosageMlPerLiter REAL,
                        pendingCapacityMl REAL,
                        pendingCurrentQuantityMl REAL,
                        medicineSyncError TEXT,
                        hasPendingCalibration INTEGER NOT NULL,
                        pendingTestDurationSec INTEGER,
                        pendingMeasuredMl REAL,
                        pendingFlowRateMlPerSec REAL,
                        calibrationSyncError TEXT,
                        hasPendingAutoDosing INTEGER NOT NULL,
                        pendingAutoEnabled INTEGER,
                        pendingIntervalMinutes INTEGER,
                        autoSyncError TEXT,
                        updatedAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                // Rebuild operation_logs cleanly (removing any old isSimulated rows)
                db.execSQL("DROP TABLE IF EXISTS operation_logs")
                db.execSQL(
                    """
                    CREATE TABLE operation_logs (
                        localId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        deviceLogId TEXT NOT NULL,
                        source TEXT NOT NULL,
                        timestampEpochMs INTEGER NOT NULL,
                        category TEXT NOT NULL,
                        operationType TEXT NOT NULL,
                        relevantValues TEXT NOT NULL,
                        resultSummary TEXT NOT NULL,
                        status TEXT NOT NULL,
                        errorCode TEXT,
                        syncedAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX index_operation_logs_deviceLogId ON operation_logs(deviceLogId)")
                db.execSQL("CREATE INDEX index_operation_logs_timestampEpochMs ON operation_logs(timestampEpochMs)")
                db.execSQL("CREATE INDEX index_operation_logs_source ON operation_logs(source)")
                db.execSQL("CREATE INDEX index_operation_logs_category ON operation_logs(category)")

                // Rebuild error_records cleanly (removing any old simulated errors)
                db.execSQL("DROP TABLE IF EXISTS error_records")
                db.execSQL(
                    """
                    CREATE TABLE error_records (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        errorKey TEXT NOT NULL,
                        errorCode TEXT,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        category TEXT NOT NULL,
                        severity TEXT NOT NULL,
                        source TEXT NOT NULL,
                        firstOccurrenceEpochMs INTEGER NOT NULL,
                        lastOccurrenceEpochMs INTEGER NOT NULL,
                        occurrenceCount INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        recommendedAction TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX index_error_records_errorKey ON error_records(errorKey)")

                // Rebuild synchronization_records cleanly
                db.execSQL("DROP TABLE IF EXISTS synchronization_records")
                db.execSQL(
                    """
                    CREATE TABLE synchronization_records (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestampEpochMs INTEGER NOT NULL,
                        section TEXT NOT NULL,
                        direction TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        status TEXT NOT NULL,
                        details TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX index_synchronization_records_timestampEpochMs ON synchronization_records(timestampEpochMs)")

                // Drop obsolete v2 sample-populated tables
                db.execSQL("DROP TABLE IF EXISTS installation_configuration")
                db.execSQL("DROP TABLE IF EXISTS simple_settings")
                db.execSQL("DROP TABLE IF EXISTS advanced_settings")
                db.execSQL("DROP TABLE IF EXISTS pump_calibration")
                db.execSQL("DROP TABLE IF EXISTS medicine_inventory")
                db.execSQL("DROP TABLE IF EXISTS notification_records")
                db.execSQL("DROP TABLE IF EXISTS device_information")
            }
        }

        fun build(context: Context): SmartDosingDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                SmartDosingDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_2_3)
                .build()
        }
    }
}
