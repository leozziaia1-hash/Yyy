package com.example.data.repository

import com.example.data.local.PeripheralDao
import com.example.data.local.UserPreferencesStore
import com.example.data.model.AppProfileRuleEntity
import com.example.data.model.BatterySource
import com.example.data.model.BatteryTelemetryEntity
import com.example.data.model.ButtonMappingEntity
import com.example.data.model.InputTrigger
import com.example.data.model.MappedAction
import com.example.data.model.PeripheralDeviceEntity
import com.example.data.model.PointerPresetEntity
import com.example.data.model.PointerShape
import com.example.data.model.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ProfileImportResult(
    val presetsImported: Int,
    val mappingsImported: Int,
    val rulesImported: Int,
)

class PeripheralRepository(
    private val dao: PeripheralDao,
    private val preferencesStore: UserPreferencesStore,
    private val runInTransaction: suspend (suspend () -> Unit) -> Unit = { block -> block() },
) {
    val devices: Flow<List<PeripheralDeviceEntity>> = dao.observeDevices()
    val recentTelemetry: Flow<List<BatteryTelemetryEntity>> = dao.observeRecentTelemetry()
    val pointerPresets: Flow<List<PointerPresetEntity>> = dao.observePointerPresets()
    val buttonMappings: Flow<List<ButtonMappingEntity>> = dao.observeButtonMappings()
    val appProfileRules: Flow<List<AppProfileRuleEntity>> = dao.observeAppProfileRules()
    val userPreferences: Flow<UserPreferences> = preferencesStore.preferences

    fun observeTelemetryForDevice(address: String): Flow<List<BatteryTelemetryEntity>> =
        dao.observeTelemetryForDevice(address)

    suspend fun ensureDefaultsSeeded() {
        runInTransaction {
            if (dao.countPointerPresets() == 0) {
                dao.insertPointerPresets(defaultPointerPresets())
            }
            if (dao.countButtonMappings() == 0) {
                dao.insertButtonMappings(defaultButtonMappings())
            }
        }
    }

    suspend fun upsertDevice(device: PeripheralDeviceEntity) {
        runInTransaction {
            val existing = dao.getDeviceByAddress(device.address)
            val merged = if (existing != null) {
                device.copy(
                    alias = existing.alias,
                    isPrimary = existing.isPrimary,
                    autoConnect = existing.autoConnect,
                    lastBatteryLevel = device.lastBatteryLevel ?: existing.lastBatteryLevel,
                    batterySource = if (device.batterySource != BatterySource.NONE) device.batterySource else existing.batterySource,
                    manufacturerName = device.manufacturerName ?: existing.manufacturerName,
                    firmwareRevision = device.firmwareRevision ?: existing.firmwareRevision,
                    vendorId = device.vendorId ?: existing.vendorId,
                    productId = device.productId ?: existing.productId,
                )
            } else {
                device
            }
            dao.upsertDevice(merged)
        }
    }

    suspend fun getDeviceByAddress(address: String): PeripheralDeviceEntity? =
        dao.getDeviceByAddress(address)

    suspend fun setPrimaryDevice(address: String) = dao.setPrimaryDevice(address)

    suspend fun updateDeviceAlias(address: String, alias: String?) =
        dao.updateDeviceAlias(address, alias?.takeIf { it.isNotBlank() })

    suspend fun removeDevice(address: String) = dao.deleteDevice(address)

    suspend fun recordBatterySample(
        address: String,
        level: Int,
        source: BatterySource,
        rssi: Int? = null,
    ) {
        val safeLevel = level.coerceIn(0, 100)
        val now = System.currentTimeMillis()
        val existing = dao.getDeviceByAddress(address)
        if (existing != null) {
            dao.upsertDevice(
                existing.copy(
                    lastBatteryLevel = safeLevel,
                    batterySource = source,
                    lastRssi = rssi ?: existing.lastRssi,
                    lastConnectedAt = now,
                )
            )
            // Deduplicate unchanged readings within 15 minutes so flat values don't wipe out drain history
            val latest = dao.getLatestTelemetryForDevice(address)
            val shouldInsertSample = latest == null ||
                latest.batteryLevel != safeLevel ||
                (now - latest.timestamp) >= TELEMETRY_DEDUP_INTERVAL_MS
            if (shouldInsertSample) {
                dao.recordTelemetryAndPrune(
                    BatteryTelemetryEntity(
                        deviceAddress = address,
                        batteryLevel = safeLevel,
                        source = source,
                        rssi = rssi,
                        timestamp = now,
                    )
                )
            }
        }
    }

    suspend fun savePointerPreset(preset: PointerPresetEntity): Long =
        dao.upsertPointerPreset(preset)

    suspend fun deleteCustomPointerPreset(id: Long) {
        runInTransaction {
            dao.deleteCustomPointerPreset(id)
            dao.remapRulesPreset(deletedId = id, fallbackId = 1L)
        }
        if (preferencesStore.preferences.first().activePointerPresetId == id) {
            preferencesStore.setActivePointerPresetId(1L)
        }
    }

    suspend fun saveButtonMapping(mapping: ButtonMappingEntity) = dao.upsertButtonMapping(mapping)

    suspend fun replaceProfileMappings(profileKey: String, mappings: List<ButtonMappingEntity>) {
        runInTransaction {
            dao.deleteMappingsForProfile(profileKey)
            mappings.forEach { dao.upsertButtonMapping(it) }
        }
    }

    suspend fun deleteButtonMapping(id: Long) = dao.deleteButtonMapping(id)

    suspend fun saveAppProfileRule(rule: AppProfileRuleEntity) = dao.upsertAppProfileRule(rule)

    suspend fun deleteAppProfileRule(id: Long) = dao.deleteAppProfileRule(id)

    suspend fun setHybridOverlayEnabled(enabled: Boolean) =
        preferencesStore.setHybridOverlayEnabled(enabled)

    suspend fun setAccessibilityDisclosureAccepted(accepted: Boolean) =
        preferencesStore.setAccessibilityDisclosureAccepted(accepted)

    suspend fun setLowBatteryThreshold(threshold: Int) =
        preferencesStore.setLowBatteryThreshold(threshold)

    suspend fun setLowBatteryAlertsEnabled(enabled: Boolean) =
        preferencesStore.setLowBatteryAlertsEnabled(enabled)

    suspend fun setActivePointerPresetId(id: Long) =
        preferencesStore.setActivePointerPresetId(id)

    suspend fun setActiveLaserMode(enabled: Boolean) =
        preferencesStore.setActiveLaserMode(enabled)

    suspend fun setActiveSpotlightMode(enabled: Boolean) =
        preferencesStore.setActiveSpotlightMode(enabled)

    suspend fun setDarkThemeEnabled(enabled: Boolean) =
        preferencesStore.setDarkThemeEnabled(enabled)

    suspend fun setBackgroundTelemetryEnabled(enabled: Boolean) =
        preferencesStore.setBackgroundTelemetryEnabled(enabled)

    suspend fun setActiveSmartModeName(name: String?) =
        preferencesStore.setActiveSmartModeName(name)

    suspend fun addForgottenAddress(address: String) =
        preferencesStore.addForgottenAddress(address)

    suspend fun removeForgottenAddress(address: String) =
        preferencesStore.removeForgottenAddress(address)

    suspend fun setPreferredHidPrimary(address: String?) =
        preferencesStore.setPreferredHidPrimary(address)

    suspend fun setHidAlias(address: String, alias: String?) =
        preferencesStore.setHidAlias(address, alias)

    suspend fun exportConfigurationJson(): String = withContext(Dispatchers.IO) {
        val allPresets = dao.observePointerPresets().first()
        val presets = allPresets.filter { !it.isBuiltIn }
        val presetsById = allPresets.associateBy { it.id }
        val mappings = dao.observeButtonMappings().first()
        val rules = dao.observeAppProfileRules().first()

        val root = JSONObject()
        root.put("schemaVersion", 2)
        root.put("exportedAt", System.currentTimeMillis())

        val presetsArr = JSONArray()
        presets.forEach { p ->
            presetsArr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("shape", p.shape.name)
                put("colorArgb", p.colorArgb)
                put("scale", p.scale.toDouble())
                put("hotspotXRatio", p.hotspotXRatio.toDouble())
                put("hotspotYRatio", p.hotspotYRatio.toDouble())
                put("haloIntensity", p.haloIntensity.toDouble())
                put("clickRippleEnabled", p.clickRippleEnabled)
            })
        }
        root.put("customPresets", presetsArr)

        val mappingsArr = JSONArray()
        mappings.forEach { m ->
            mappingsArr.put(JSONObject().apply {
                put("profileKey", m.profileKey)
                put("trigger", m.trigger.name)
                put("action", m.action.name)
                put("targetAppPackage", m.targetAppPackage)
                put("isEnabled", m.isEnabled)
            })
        }
        root.put("buttonMappings", mappingsArr)

        val rulesArr = JSONArray()
        rules.forEach { r ->
            rulesArr.put(JSONObject().apply {
                put("packageName", r.packageName)
                put("appDisplayName", r.appDisplayName)
                put("pointerPresetId", r.pointerPresetId)
                put("pointerPresetName", presetsById[r.pointerPresetId]?.name ?: "")
                put("sensitivityMultiplier", r.sensitivityMultiplier.toDouble())
                put("reverseScroll", r.reverseScroll)
                put("laserModeEnabled", r.laserModeEnabled)
                put("isEnabled", r.isEnabled)
            })
        }
        root.put("appRules", rulesArr)

        return@withContext root.toString(2)
    }

    suspend fun importConfigurationJson(rawJson: String): ProfileImportResult = withContext(Dispatchers.IO) {
        val root = JSONObject(rawJson)
        val presetsArr = root.optJSONArray("customPresets")
        val mappingsArr = root.optJSONArray("buttonMappings")
        val rulesArr = root.optJSONArray("appRules")

        if (root.has("customPresets")) require(presetsArr != null) { "Formato inválido en customPresets" }
        if (root.has("buttonMappings")) require(mappingsArr != null) { "Formato inválido en buttonMappings" }
        if (root.has("appRules")) require(rulesArr != null) { "Formato inválido en appRules" }

        val hasAnySection = presetsArr != null || mappingsArr != null || rulesArr != null
        require(hasAnySection) { "Archivo JSON no pertenece a NexusHID" }

        var presetsCount = 0
        var mappingsCount = 0
        var rulesCount = 0
        var importedGlobalMapping = false

        runInTransaction {
            val existingPresets = dao.observePointerPresets().first().toMutableList()
            val presetIdMap = mutableMapOf<Long, Long>()
            existingPresets.filter { it.isBuiltIn }.forEach { presetIdMap[it.id] = it.id }

            if (presetsArr != null) {
                for (i in 0 until presetsArr.length()) {
                    val obj = presetsArr.optJSONObject(i) ?: continue
                    val name = obj.optNonNullString("name", "Preset Importado").ifBlank { "Preset Importado" }
                    val shape = PointerShape.entries.firstOrNull { it.name == obj.optNonNullString("shape") }
                        ?: PointerShape.TACTICAL_ARROW
                    val oldId = obj.optLong("id", -1L)
                    val matchedExisting = existingPresets.firstOrNull {
                        !it.isBuiltIn && it.name.equals(name, ignoreCase = true) && it.shape == shape
                    }
                    val rawColor = obj.optLong("colorArgb", 0xFF0A84FFL) and 0xFFFFFFFFL
                    val alpha = (rawColor ushr 24) and 0xFFL
                    val safeColor = when {
                        alpha == 0L && (rawColor and 0x00FFFFFFL) == 0L -> 0xFF0A84FFL
                        alpha < 0x40L -> rawColor or 0xFF000000L
                        else -> rawColor
                    }
                    val entity = PointerPresetEntity(
                        id = matchedExisting?.id ?: 0L,
                        name = name,
                        shape = shape,
                        colorArgb = safeColor,
                        scale = obj.optDouble("scale", 1.1).toFloat().coerceIn(0.75f, 2.10f),
                        hotspotXRatio = obj.optDouble("hotspotXRatio", 0.2).toFloat().coerceIn(0.05f, 0.95f),
                        hotspotYRatio = obj.optDouble("hotspotYRatio", 0.2).toFloat().coerceIn(0.05f, 0.95f),
                        haloIntensity = obj.optDouble("haloIntensity", 0.4).toFloat().coerceIn(0f, 1f),
                        clickRippleEnabled = obj.optBoolean("clickRippleEnabled", true),
                        isBuiltIn = false,
                    )
                    val insertedId = dao.upsertPointerPreset(entity)
                    val finalId = if (entity.id > 0L) entity.id else insertedId
                    if (oldId > 0L) {
                        presetIdMap[oldId] = finalId
                    }
                    if (matchedExisting == null) {
                        existingPresets.add(entity.copy(id = finalId))
                    }
                    presetsCount++
                }
            }

            val existingMappings = dao.observeButtonMappings().first()
            if (mappingsArr != null) {
                for (i in 0 until mappingsArr.length()) {
                    val obj = mappingsArr.optJSONObject(i) ?: continue
                    val trigger = InputTrigger.entries.firstOrNull { it.name == obj.optNonNullString("trigger") } ?: continue
                    val action = MappedAction.entries.firstOrNull { it.name == obj.optNonNullString("action") } ?: continue
                    val profileKey = obj.optNonNullString("profileKey", "GLOBAL").ifBlank { "GLOBAL" }
                    if (profileKey == "GLOBAL") {
                        importedGlobalMapping = true
                    }
                    val existingId = existingMappings.firstOrNull {
                        it.profileKey == profileKey && it.trigger == trigger
                    }?.id ?: 0L
                    dao.upsertButtonMapping(
                        ButtonMappingEntity(
                            id = existingId,
                            profileKey = profileKey,
                            trigger = trigger,
                            action = action,
                            targetAppPackage = obj.optNonNullString("targetAppPackage").takeIf { it.isNotBlank() },
                            isEnabled = obj.optBoolean("isEnabled", true),
                        )
                    )
                    mappingsCount++
                }
            }

            val allPresetsAfterImport = dao.observePointerPresets().first()
            val validPresetIds = allPresetsAfterImport.map { it.id }.toSet()
            val existingRules = dao.observeAppProfileRules().first()

            if (rulesArr != null) {
                for (i in 0 until rulesArr.length()) {
                    val obj = rulesArr.optJSONObject(i) ?: continue
                    val pkg = obj.optNonNullString("packageName")
                    if (pkg.isBlank()) continue
                    val rawPresetId = obj.optLong("pointerPresetId", 1L)
                    val rawPresetName = obj.optNonNullString("pointerPresetName", "")
                    val resolvedPresetId = presetIdMap[rawPresetId]
                        ?: allPresetsAfterImport.firstOrNull {
                            rawPresetName.isNotBlank() && it.name.equals(rawPresetName, ignoreCase = true)
                        }?.id
                        ?: rawPresetId.takeIf { it in validPresetIds }
                        ?: 1L
                    val existingRuleId = existingRules.firstOrNull { it.packageName == pkg }?.id ?: 0L
                    dao.upsertAppProfileRule(
                        AppProfileRuleEntity(
                            id = existingRuleId,
                            packageName = pkg,
                            appDisplayName = obj.optNonNullString("appDisplayName", pkg).ifBlank { pkg },
                            pointerPresetId = resolvedPresetId,
                            sensitivityMultiplier = obj.optDouble("sensitivityMultiplier", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                            reverseScroll = obj.optBoolean("reverseScroll", false),
                            laserModeEnabled = obj.optBoolean("laserModeEnabled", false),
                            isEnabled = obj.optBoolean("isEnabled", true),
                        )
                    )
                    rulesCount++
                }
            }
        }

        if (importedGlobalMapping) {
            preferencesStore.setActiveSmartModeName(null)
        }

        return@withContext ProfileImportResult(presetsCount, mappingsCount, rulesCount)
    }

    private fun JSONObject.optNonNullString(key: String, fallback: String = ""): String {
        if (!has(key) || isNull(key)) return fallback
        return optString(key, fallback)
    }

    companion object {
        private const val TELEMETRY_DEDUP_INTERVAL_MS = 15 * 60_000L

        fun defaultPointerPresets(): List<PointerPresetEntity> = listOf(
            PointerPresetEntity(
                id = 1L,
                name = "Flecha Táctica",
                shape = PointerShape.TACTICAL_ARROW,
                colorArgb = 0xFF0A84FFL,
                scale = 1.15f,
                hotspotXRatio = 0.14f,
                hotspotYRatio = 0.14f,
                haloIntensity = 0.35f,
                clickRippleEnabled = true,
                isBuiltIn = true,
            ),
            PointerPresetEntity(
                id = 2L,
                name = "Retícula Precisión",
                shape = PointerShape.PRECISION_RETICLE,
                colorArgb = 0xFF30D158L,
                scale = 1.25f,
                hotspotXRatio = 0.50f,
                hotspotYRatio = 0.50f,
                haloIntensity = 0.45f,
                clickRippleEnabled = true,
                isBuiltIn = true,
            ),
            PointerPresetEntity(
                id = 3L,
                name = "Anillo Minimal",
                shape = PointerShape.MINIMAL_RING,
                colorArgb = 0xFFF5F5F7L,
                scale = 1.0f,
                hotspotXRatio = 0.50f,
                hotspotYRatio = 0.50f,
                haloIntensity = 0.20f,
                clickRippleEnabled = false,
                isBuiltIn = true,
            ),
            PointerPresetEntity(
                id = 4L,
                name = "Láser Presentación",
                shape = PointerShape.LASER_PRESENTER,
                colorArgb = 0xFFBF5AF2L,
                scale = 1.45f,
                hotspotXRatio = 0.50f,
                hotspotYRatio = 0.50f,
                haloIntensity = 0.85f,
                clickRippleEnabled = true,
                isBuiltIn = true,
            ),
            PointerPresetEntity(
                id = 5L,
                name = "Alto Contraste",
                shape = PointerShape.HIGH_CONTRAST_HAND,
                colorArgb = 0xFFFF9F0AL,
                scale = 1.55f,
                hotspotXRatio = 0.25f,
                hotspotYRatio = 0.12f,
                haloIntensity = 0.65f,
                clickRippleEnabled = true,
                isBuiltIn = true,
            ),
        )

        fun defaultButtonMappings(): List<ButtonMappingEntity> = listOf(
            ButtonMappingEntity(
                profileKey = "GLOBAL",
                trigger = InputTrigger.SIDE_BACK,
                action = MappedAction.GLOBAL_BACK,
                isEnabled = true,
            ),
            ButtonMappingEntity(
                profileKey = "GLOBAL",
                trigger = InputTrigger.SIDE_FORWARD,
                action = MappedAction.GLOBAL_RECENTS,
                isEnabled = true,
            ),
            ButtonMappingEntity(
                profileKey = "GLOBAL",
                trigger = InputTrigger.MIDDLE_CLICK,
                action = MappedAction.GLOBAL_HOME,
                isEnabled = true,
            ),
            ButtonMappingEntity(
                profileKey = "GLOBAL",
                trigger = InputTrigger.GESTURE_SWIPE_UP,
                action = MappedAction.CUSTOM_SWIPE_UP,
                isEnabled = true,
            ),
            ButtonMappingEntity(
                profileKey = "GLOBAL",
                trigger = InputTrigger.GESTURE_SWIPE_DOWN,
                action = MappedAction.CUSTOM_SWIPE_DOWN,
                isEnabled = true,
            ),
        )
    }
}
