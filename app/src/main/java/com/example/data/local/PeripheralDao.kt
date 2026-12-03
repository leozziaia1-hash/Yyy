package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.example.data.model.AppProfileRuleEntity
import com.example.data.model.BatteryTelemetryEntity
import com.example.data.model.ButtonMappingEntity
import com.example.data.model.PeripheralDeviceEntity
import com.example.data.model.PointerPresetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PeripheralDao {

    @Query("SELECT * FROM peripheral_devices ORDER BY isPrimary DESC, lastConnectedAt DESC")
    fun observeDevices(): Flow<List<PeripheralDeviceEntity>>

    @Query("SELECT * FROM peripheral_devices WHERE address = :address LIMIT 1")
    suspend fun getDeviceByAddress(address: String): PeripheralDeviceEntity?

    @Upsert
    suspend fun upsertDevice(device: PeripheralDeviceEntity)

    @Query("UPDATE peripheral_devices SET isPrimary = (address = :address)")
    suspend fun setPrimaryDevice(address: String)

    @Query("UPDATE peripheral_devices SET alias = :alias WHERE address = :address")
    suspend fun updateDeviceAlias(address: String, alias: String?)

    @Query("DELETE FROM peripheral_devices WHERE address = :address")
    suspend fun deleteDevice(address: String)

    @Query("SELECT * FROM battery_telemetry WHERE deviceAddress = :address ORDER BY timestamp DESC LIMIT 40")
    fun observeTelemetryForDevice(address: String): Flow<List<BatteryTelemetryEntity>>

    @Query("SELECT * FROM battery_telemetry ORDER BY timestamp DESC LIMIT 120")
    fun observeRecentTelemetry(): Flow<List<BatteryTelemetryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTelemetry(sample: BatteryTelemetryEntity)

    @Query(
        "DELETE FROM battery_telemetry WHERE deviceAddress = :address AND id NOT IN " +
            "(SELECT id FROM battery_telemetry WHERE deviceAddress = :address ORDER BY timestamp DESC LIMIT 60)"
    )
    suspend fun pruneTelemetry(address: String)

    @Query("SELECT * FROM pointer_presets ORDER BY isBuiltIn DESC, id ASC")
    fun observePointerPresets(): Flow<List<PointerPresetEntity>>

    @Query("SELECT COUNT(*) FROM pointer_presets")
    suspend fun countPointerPresets(): Int

    @Upsert
    suspend fun upsertPointerPreset(preset: PointerPresetEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPointerPresets(presets: List<PointerPresetEntity>)

    @Query("DELETE FROM pointer_presets WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustomPointerPreset(id: Long)

    @Query("SELECT * FROM button_mappings ORDER BY profileKey ASC, id ASC")
    fun observeButtonMappings(): Flow<List<ButtonMappingEntity>>

    @Query("SELECT COUNT(*) FROM button_mappings")
    suspend fun countButtonMappings(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertButtonMapping(mapping: ButtonMappingEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertButtonMappings(mappings: List<ButtonMappingEntity>)

    @Query("DELETE FROM button_mappings WHERE id = :id")
    suspend fun deleteButtonMapping(id: Long)

    @Query("SELECT * FROM app_profile_rules ORDER BY appDisplayName ASC")
    fun observeAppProfileRules(): Flow<List<AppProfileRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppProfileRule(rule: AppProfileRuleEntity)

    @Query("DELETE FROM app_profile_rules WHERE id = :id")
    suspend fun deleteAppProfileRule(id: Long)

    @Query("SELECT * FROM battery_telemetry WHERE deviceAddress = :address ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestTelemetryForDevice(address: String): BatteryTelemetryEntity?

    @Query("DELETE FROM button_mappings WHERE profileKey = :profileKey")
    suspend fun deleteMappingsForProfile(profileKey: String)

    @Query("UPDATE app_profile_rules SET pointerPresetId = :fallbackId WHERE pointerPresetId = :deletedId")
    suspend fun remapRulesPreset(deletedId: Long, fallbackId: Long)

    @Transaction
    suspend fun recordTelemetryAndPrune(sample: BatteryTelemetryEntity) {
        insertTelemetry(sample)
        pruneTelemetry(sample.deviceAddress)
    }
}
