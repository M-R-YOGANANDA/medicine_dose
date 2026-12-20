package com.smartdosing.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartdosing.app.data.model.ErrorStatus
import com.smartdosing.app.data.model.LogSource
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceConnectionConfigDao {
    @Query("SELECT * FROM device_connection_config WHERE id = 1")
    fun observe(): Flow<DeviceConnectionConfigEntity?>

    @Query("SELECT * FROM device_connection_config WHERE id = 1")
    suspend fun getOnce(): DeviceConnectionConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DeviceConnectionConfigEntity)
}

@Dao
interface ConfirmedTankConfigDao {
    @Query("SELECT * FROM confirmed_tank_config WHERE id = 1")
    fun observe(): Flow<ConfirmedTankConfigEntity?>

    @Query("SELECT * FROM confirmed_tank_config WHERE id = 1")
    suspend fun getOnce(): ConfirmedTankConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConfirmedTankConfigEntity)
}

@Dao
interface ConfirmedMedicineConfigDao {
    @Query("SELECT * FROM confirmed_medicine_config WHERE id = 1")
    fun observe(): Flow<ConfirmedMedicineConfigEntity?>

    @Query("SELECT * FROM confirmed_medicine_config WHERE id = 1")
    suspend fun getOnce(): ConfirmedMedicineConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConfirmedMedicineConfigEntity)
}

@Dao
interface ConfirmedPumpCalibrationDao {
    @Query("SELECT * FROM confirmed_pump_calibration WHERE id = 1")
    fun observe(): Flow<ConfirmedPumpCalibrationEntity?>

    @Query("SELECT * FROM confirmed_pump_calibration WHERE id = 1")
    suspend fun getOnce(): ConfirmedPumpCalibrationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConfirmedPumpCalibrationEntity)
}

@Dao
interface ConfirmedAutoDosingConfigDao {
    @Query("SELECT * FROM confirmed_auto_dosing_config WHERE id = 1")
    fun observe(): Flow<ConfirmedAutoDosingConfigEntity?>

    @Query("SELECT * FROM confirmed_auto_dosing_config WHERE id = 1")
    suspend fun getOnce(): ConfirmedAutoDosingConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConfirmedAutoDosingConfigEntity)
}

@Dao
interface PendingLocalSettingsDao {
    @Query("SELECT * FROM pending_local_settings WHERE id = 1")
    fun observe(): Flow<PendingLocalSettingsEntity?>

    @Query("SELECT * FROM pending_local_settings WHERE id = 1")
    suspend fun getOnce(): PendingLocalSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingLocalSettingsEntity)
}

@Dao
interface OperationLogDao {
    @Query("SELECT * FROM operation_logs ORDER BY timestampEpochMs DESC, localId DESC")
    fun observeAllDesc(): Flow<List<OperationLogEntity>>

    @Query("SELECT * FROM operation_logs WHERE source = :source ORDER BY timestampEpochMs DESC, localId DESC")
    fun observeBySource(source: LogSource): Flow<List<OperationLogEntity>>

    @Query("SELECT * FROM operation_logs ORDER BY timestampEpochMs DESC, localId DESC")
    suspend fun getAllOnce(): List<OperationLogEntity>

    @Query("SELECT deviceLogId FROM operation_logs")
    suspend fun getExistingDeviceLogIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoringDuplicates(logs: List<OperationLogEntity>): List<Long>
}

@Dao
interface ErrorRecordDao {
    @Query("SELECT * FROM error_records ORDER BY lastOccurrenceEpochMs DESC")
    fun observeAll(): Flow<List<ErrorRecordEntity>>

    @Query("SELECT * FROM error_records WHERE status = :status ORDER BY lastOccurrenceEpochMs DESC")
    fun observeByStatus(status: ErrorStatus): Flow<List<ErrorRecordEntity>>

    @Query("SELECT COUNT(*) FROM error_records WHERE status = 'ACTIVE'")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT * FROM error_records WHERE errorKey = :key LIMIT 1")
    suspend fun getByKey(key: String): ErrorRecordEntity?

    @Query("SELECT * FROM error_records")
    suspend fun getAllOnce(): List<ErrorRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ErrorRecordEntity)
}

@Dao
interface SynchronizationRecordDao {
    @Query("SELECT * FROM synchronization_records ORDER BY timestampEpochMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<SynchronizationRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SynchronizationRecordEntity)
}
