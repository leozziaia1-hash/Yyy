package com.example.ui.viewmodel

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.bluetooth.ConnectionPhase
import com.example.bluetooth.HardwareCapabilities
import com.example.bluetooth.InstalledAppInfo
import com.example.bluetooth.LivePeripheralState
import com.example.data.analytics.BatteryAnalyticsCalculator
import com.example.data.analytics.BatteryAnalyticsSummary
import com.example.data.model.AppProfileRuleEntity
import com.example.data.model.BatteryTelemetryEntity
import com.example.data.model.ButtonMappingEntity
import com.example.data.model.InputTrigger
import com.example.data.model.MappedAction
import com.example.data.model.PeripheralDeviceEntity
import com.example.data.model.PointerPresetEntity
import com.example.data.model.SmartMode
import com.example.data.model.UserPreferences
import com.example.data.repository.PeripheralRepository
import com.example.data.repository.ProfileImportResult
import com.example.pointer.ActiveProfileContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PendingAccessibilityRequest {
    data object ToggleHybridOverlay : PendingAccessibilityRequest
    data object EnableLaserMode : PendingAccessibilityRequest
    data object EnableSpotlightMode : PendingAccessibilityRequest
    data class ApplySmartMode(val mode: SmartMode, val toastMessage: String) : PendingAccessibilityRequest
    data class DispatchTrigger(val scopeKey: String, val trigger: InputTrigger) : PendingAccessibilityRequest
}

data class NexusUiState(
    val capabilities: HardwareCapabilities = HardwareCapabilities(),
    val peripherals: List<LivePeripheralState> = emptyList(),
    val primaryPeripheral: LivePeripheralState? = null,
    val telemetryHistory: List<BatteryTelemetryEntity> = emptyList(),
    val batteryAnalytics: BatteryAnalyticsSummary = BatteryAnalyticsSummary(null, null, null, null, null, 0),
    val pointerPresets: List<PointerPresetEntity> = emptyList(),
    val activeProfileContext: ActiveProfileContext = ActiveProfileContext(),
    val buttonMappings: List<ButtonMappingEntity> = emptyList(),
    val appProfileRules: List<AppProfileRuleEntity> = emptyList(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val preferences: UserPreferences = UserPreferences(),
    val activeSmartMode: SmartMode? = null,
    val isScanning: Boolean = false,
    val isAccessibilityServiceEnabled: Boolean = false,
    val lastExecutedAction: String? = null,
    val statusBanner: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class NexusViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val repo = container.repository
    private val btEngine = container.bluetoothEngine
    private val orchestrator = container.profileOrchestrator

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    private var pendingAccessibilityRequest: PendingAccessibilityRequest? = null
    private var visitedAccessibilitySettings: Boolean = false
    var pendingStartMonitorService: Boolean = false
    var pendingStartAfterBtPermission: Boolean = false

    private val mergedPeripheralsFlow = combine(
        btEngine.livePeripherals,
        repo.devices,
        repo.userPreferences,
    ) { liveMap, savedDevices, prefs ->
        val visibleSaved = savedDevices.filterNot { it.address.uppercase() in prefs.forgottenAddresses }
        mergePeripherals(liveMap, visibleSaved, prefs)
    }

    private val primaryTelemetryFlow = mergedPeripheralsFlow
        .map { list ->
            val primary = list.firstOrNull { it.isPrimary }
                ?: list.firstOrNull { it.isConnectedOrActive }
                ?: list.firstOrNull()
            primary?.address
        }
        .distinctUntilChanged()
        .flatMapLatest { address ->
            if (address != null) repo.observeTelemetryForDevice(address) else flowOf(emptyList())
        }

    private val coreDataFlow = combine(
        btEngine.capabilities,
        mergedPeripheralsFlow,
        primaryTelemetryFlow,
        repo.pointerPresets,
    ) { caps, mergedPeripherals, primaryTelemetry, presets ->
        CoreDataBundle(caps, mergedPeripherals, primaryTelemetry, presets)
    }

    private val rulesAndPrefsFlow = combine(
        repo.buttonMappings,
        repo.appProfileRules,
        repo.userPreferences,
        orchestrator.activeContext,
        _installedApps,
    ) { mappings, rules, prefs, activeCtx, apps ->
        RulesPrefsBundle(mappings, rules, prefs, activeCtx, apps)
    }

    private val serviceStatusFlow = combine(
        btEngine.isScanning,
        orchestrator.isAccessibilityServiceConnected,
        orchestrator.lastExecutedAction,
        btEngine.statusBanner,
    ) { scanning, a11yConnected, lastAction, banner ->
        ServiceStatusBundle(scanning, a11yConnected, lastAction, banner)
    }

    val uiState: StateFlow<NexusUiState> = combine(
        coreDataFlow,
        rulesAndPrefsFlow,
        serviceStatusFlow,
    ) { core, rulesPrefs, status ->
        val mergedPeripherals = core.mergedPeripherals
        val primary = mergedPeripherals.firstOrNull { it.isPrimary }
            ?: mergedPeripherals.firstOrNull { it.isConnectedOrActive }
            ?: mergedPeripherals.firstOrNull()

        val primaryHistory = core.telemetry.reversed()
        val analytics = BatteryAnalyticsCalculator.compute(primaryHistory, primary?.batteryLevel)
        val activeMode = rulesPrefs.prefs.activeSmartModeName?.let { savedName ->
            SmartMode.entries.firstOrNull { it.name == savedName }
        }

        NexusUiState(
            capabilities = core.caps,
            peripherals = mergedPeripherals,
            primaryPeripheral = primary,
            telemetryHistory = primaryHistory,
            batteryAnalytics = analytics,
            pointerPresets = core.presets.ifEmpty { PeripheralRepository.defaultPointerPresets() },
            activeProfileContext = rulesPrefs.activeCtx,
            buttonMappings = rulesPrefs.mappings,
            appProfileRules = rulesPrefs.rules,
            installedApps = rulesPrefs.apps,
            preferences = rulesPrefs.prefs,
            activeSmartMode = activeMode,
            isScanning = status.scanning,
            isAccessibilityServiceEnabled = status.a11yConnected,
            lastExecutedAction = status.lastAction,
            statusBanner = status.banner,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = NexusUiState(),
    )

    init {
        viewModelScope.launch {
            _installedApps.value = container.installedAppsProvider.loadLaunchableApps()
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Keep BluetoothEngine monitoring alive in NexusHidApp/PeripheralMonitorService;
        // only stop active discovery if UI goes away.
        btEngine.stopBleScan()
    }

    fun refreshBluetoothState(isAccessibilityEnabledInSystem: Boolean) {
        orchestrator.setAccessibilityServiceConnected(isAccessibilityEnabledInSystem)
        btEngine.refreshCapabilitiesAndInventory()
        viewModelScope.launch {
            _installedApps.value = container.installedAppsProvider.loadLaunchableApps()
        }
    }

    fun startBleScan() = btEngine.startBleScan()

    fun stopBleScan() = btEngine.stopBleScan()

    fun connectPeripheral(address: String) = btEngine.connectToPeripheral(address)

    fun disconnectPeripheral(address: String) = btEngine.disconnectPeripheral(address)

    fun refreshBattery(address: String) = btEngine.refreshBatteryNow(address)

    fun measureLinkLatency(address: String) = btEngine.measureLinkLatency(address)

    fun pingPeripheralSignal(address: String) = btEngine.pingPeripheralSignal(address)

    fun clearBanner() = btEngine.clearStatusBanner()

    fun launchCompanionPairing(
        onChooserReady: (IntentSender) -> Unit,
        onError: (String) -> Unit,
    ) {
        btEngine.requestCompanionPairing(onChooserReady, onError)
    }

    fun onCompanionPairingResult(data: Intent?) {
        btEngine.handleCompanionResult(data)
    }

    fun setPrimaryPeripheral(address: String) {
        val normalized = address.uppercase()
        btEngine.setPrimaryInMemory(normalized)
        viewModelScope.launch {
            if (BluetoothAdapter.checkBluetoothAddress(normalized) &&
                repo.getDeviceByAddress(normalized) == null
            ) {
                val live = uiState.value.peripherals.firstOrNull { it.address.equals(normalized, ignoreCase = true) }
                if (live != null) {
                    repo.upsertDevice(live.toEntity(isPrimaryOverride = true))
                }
            }
            repo.setPrimaryDevice(normalized)
        }
    }

    fun renamePeripheral(address: String, newAlias: String) {
        val normalized = address.uppercase()
        btEngine.updateAliasInMemory(normalized, newAlias)
        viewModelScope.launch {
            if (BluetoothAdapter.checkBluetoothAddress(normalized) &&
                repo.getDeviceByAddress(normalized) == null
            ) {
                val live = uiState.value.peripherals.firstOrNull { it.address.equals(normalized, ignoreCase = true) }
                if (live != null) {
                    repo.upsertDevice(live.toEntity())
                }
            }
            repo.updateDeviceAlias(normalized, newAlias)
        }
    }

    private fun LivePeripheralState.toEntity(isPrimaryOverride: Boolean? = null): PeripheralDeviceEntity =
        PeripheralDeviceEntity(
            address = address,
            name = name,
            alias = alias,
            category = category,
            transport = transport,
            vendorId = vendorId,
            productId = productId,
            manufacturerName = manufacturer,
            firmwareRevision = firmware,
            lastBatteryLevel = batteryLevel,
            batterySource = batterySource,
            lastRssi = rssi,
            isPrimary = isPrimaryOverride ?: isPrimary,
            lastConnectedAt = lastSeenAt,
        )

    fun forgetSavedPeripheral(address: String) {
        viewModelScope.launch {
            btEngine.forgetPeripheral(address)
            repo.removeDevice(address)
        }
    }

    fun selectPointerPreset(presetId: Long) {
        viewModelScope.launch {
            repo.setActivePointerPresetId(presetId)
            repo.setActiveSmartModeName(null)
        }
    }

    fun savePointerPreset(preset: PointerPresetEntity, activateImmediately: Boolean = true) {
        viewModelScope.launch {
            val savedId = repo.savePointerPreset(preset)
            if (activateImmediately) {
                repo.setActivePointerPresetId(if (preset.id > 0L) preset.id else savedId)
                repo.setActiveSmartModeName(null)
            }
        }
    }

    fun deleteCustomPointerPreset(id: Long) {
        viewModelScope.launch {
            repo.deleteCustomPointerPreset(id)
        }
    }

    fun saveButtonMapping(
        profileKey: String,
        trigger: InputTrigger,
        action: MappedAction,
        targetAppPackage: String? = null,
    ) {
        viewModelScope.launch {
            val existing = uiState.value.buttonMappings.firstOrNull {
                it.profileKey == profileKey && it.trigger == trigger
            }
            repo.saveButtonMapping(
                ButtonMappingEntity(
                    id = existing?.id ?: 0L,
                    profileKey = profileKey,
                    trigger = trigger,
                    action = action,
                    targetAppPackage = if (action == MappedAction.LAUNCH_APP) targetAppPackage else null,
                    isEnabled = true,
                )
            )
            if (profileKey == "GLOBAL") {
                repo.setActiveSmartModeName(null)
            }
        }
    }

    fun toggleButtonMapping(mapping: ButtonMappingEntity) {
        viewModelScope.launch {
            repo.saveButtonMapping(mapping.copy(isEnabled = !mapping.isEnabled))
            if (mapping.profileKey == "GLOBAL") {
                repo.setActiveSmartModeName(null)
            }
        }
    }

    fun deleteButtonMapping(id: Long) {
        viewModelScope.launch {
            val target = uiState.value.buttonMappings.firstOrNull { it.id == id }
            repo.deleteButtonMapping(id)
            if (target?.profileKey == "GLOBAL") {
                repo.setActiveSmartModeName(null)
            }
        }
    }

    fun saveAppProfileRule(rule: AppProfileRuleEntity) {
        viewModelScope.launch {
            repo.saveAppProfileRule(rule)
        }
    }

    fun toggleAppProfileRule(rule: AppProfileRuleEntity) {
        viewModelScope.launch {
            repo.saveAppProfileRule(rule.copy(isEnabled = !rule.isEnabled))
        }
    }

    fun deleteAppProfileRule(id: Long) {
        viewModelScope.launch {
            repo.deleteAppProfileRule(id)
        }
    }

    fun setHybridOverlayEnabled(enabled: Boolean) {
        if (!enabled) {
            orchestrator.setLaserEnabledFromUi(false)
        }
        viewModelScope.launch {
            repo.setHybridOverlayEnabled(enabled)
            if (!enabled) {
                repo.setActiveLaserMode(false)
                repo.setActiveSpotlightMode(false)
            }
        }
    }

    fun acceptAccessibilityDisclosure() {
        viewModelScope.launch {
            repo.setAccessibilityDisclosureAccepted(true)
        }
    }

    fun setActiveLaserMode(enabled: Boolean) {
        orchestrator.setLaserEnabledFromUi(enabled)
        viewModelScope.launch {
            if (enabled) {
                repo.setHybridOverlayEnabled(true)
            }
            repo.setActiveLaserMode(enabled)
        }
    }

    fun setActiveSpotlightMode(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                repo.setHybridOverlayEnabled(true)
            }
            repo.setActiveSpotlightMode(enabled)
        }
    }

    fun setLowBatteryThreshold(threshold: Int) {
        viewModelScope.launch {
            repo.setLowBatteryThreshold(threshold)
        }
    }

    fun setLowBatteryAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setLowBatteryAlertsEnabled(enabled)
        }
    }

    fun setDarkThemeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setDarkThemeEnabled(enabled)
        }
    }

    fun setBackgroundTelemetryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setBackgroundTelemetryEnabled(enabled)
        }
    }

    fun applySmartMode(mode: SmartMode, accessibilityReady: Boolean) {
        viewModelScope.launch {
            repo.setActiveSmartModeName(mode.name)
            repo.setActivePointerPresetId(mode.recommendedPresetId)
            if (accessibilityReady) {
                orchestrator.setLaserEnabledFromUi(mode.enableLaser)
                repo.setActiveLaserMode(mode.enableLaser)
                repo.setActiveSpotlightMode(mode.enableSpotlight)
                repo.setHybridOverlayEnabled(mode.enableLaser || mode.enableSpotlight)
            } else {
                orchestrator.setLaserEnabledFromUi(false)
                repo.setActiveLaserMode(false)
                repo.setActiveSpotlightMode(false)
                repo.setHybridOverlayEnabled(false)
            }
            val replaced = mode.mappings.map { (trigger, action) ->
                ButtonMappingEntity(
                    id = 0L,
                    profileKey = "GLOBAL",
                    trigger = trigger,
                    action = action,
                    targetAppPackage = null,
                    isEnabled = true,
                )
            }
            repo.replaceProfileMappings("GLOBAL", replaced)
        }
    }

    fun dispatchInputTrigger(trigger: InputTrigger): MappedAction? =
        orchestrator.dispatchTrigger(trigger)

    fun dispatchInputTriggerInScope(profileKey: String, trigger: InputTrigger): MappedAction? =
        orchestrator.dispatchTriggerForScope(profileKey, trigger)

    fun stageAccessibilityRequest(request: PendingAccessibilityRequest?) {
        pendingAccessibilityRequest = request
        visitedAccessibilitySettings = false
    }

    fun markVisitedAccessibilitySettings() {
        visitedAccessibilitySettings = true
    }

    fun clearPendingAccessibilityRequest() {
        pendingAccessibilityRequest = null
        visitedAccessibilitySettings = false
    }

    fun resolvePendingAccessibilityRequest(isAccessibilityEnabled: Boolean) {
        val pending = pendingAccessibilityRequest ?: run {
            visitedAccessibilitySettings = false
            return
        }
        if (isAccessibilityEnabled) {
            pendingAccessibilityRequest = null
            visitedAccessibilitySettings = false
            when (pending) {
                PendingAccessibilityRequest.ToggleHybridOverlay -> setHybridOverlayEnabled(true)
                PendingAccessibilityRequest.EnableLaserMode -> setActiveLaserMode(true)
                PendingAccessibilityRequest.EnableSpotlightMode -> setActiveSpotlightMode(true)
                is PendingAccessibilityRequest.ApplySmartMode -> {
                    applySmartMode(pending.mode, accessibilityReady = true)
                    _uiMessages.tryEmit(pending.toastMessage)
                }
                is PendingAccessibilityRequest.DispatchTrigger -> {
                    val executed = dispatchInputTriggerInScope(pending.scopeKey, pending.trigger)
                    if (executed != null) {
                        _uiMessages.tryEmit("Ejecutado: ${executed.labelEs}")
                    }
                }
            }
        } else if (visitedAccessibilitySettings) {
            pendingAccessibilityRequest = null
            visitedAccessibilitySettings = false
        }
    }

    fun isAccessibilityRequiredForTrigger(profileKey: String?, trigger: InputTrigger): Boolean {
        val action = if (profileKey == null) {
            uiState.value.activeProfileContext.effectiveMappings[trigger]
        } else {
            val mappings = uiState.value.buttonMappings
            val match = if (profileKey != "GLOBAL") {
                mappings.firstOrNull { it.profileKey == profileKey && it.trigger == trigger }
            } else {
                null
            }
            if (match != null) {
                if (match.isEnabled) match.action else null
            } else {
                mappings.firstOrNull { it.profileKey == "GLOBAL" && it.trigger == trigger && it.isEnabled }?.action
            }
        }
        return action != null && orchestrator.requiresAccessibilityService(action)
    }

    suspend fun exportProfilesJson(): String = repo.exportConfigurationJson()

    suspend fun importProfilesJson(rawJson: String): ProfileImportResult =
        repo.importConfigurationJson(rawJson)

    private fun mergePeripherals(
        liveMap: Map<String, LivePeripheralState>,
        savedDevices: List<PeripheralDeviceEntity>,
        prefs: UserPreferences,
    ): List<LivePeripheralState> {
        val merged = liveMap.toMutableMap()
        val hidPrimary = prefs.preferredHidPrimary?.uppercase()
        val hasHidPrimary = !hidPrimary.isNullOrBlank() && merged.containsKey(hidPrimary)
        val anySavedPrimary = !hasHidPrimary && savedDevices.any { it.isPrimary }
        savedDevices.forEach { saved ->
            val live = merged[saved.address]
            if (live != null) {
                merged[saved.address] = live.copy(
                    alias = saved.alias ?: live.alias,
                    isPrimary = when {
                        hasHidPrimary -> saved.address.equals(hidPrimary, ignoreCase = true)
                        anySavedPrimary -> saved.isPrimary
                        else -> live.isPrimary
                    },
                    batteryLevel = live.batteryLevel ?: saved.lastBatteryLevel,
                    batterySource = if (live.batteryLevel != null) live.batterySource else saved.batterySource,
                    manufacturer = live.manufacturer ?: saved.manufacturerName,
                    firmware = live.firmware ?: saved.firmwareRevision,
                    vendorId = live.vendorId ?: saved.vendorId,
                    productId = live.productId ?: saved.productId,
                )
            } else {
                merged[saved.address] = LivePeripheralState(
                    address = saved.address,
                    name = saved.name,
                    alias = saved.alias,
                    category = saved.category,
                    transport = saved.transport,
                    connectionPhase = ConnectionPhase.DISCONNECTED,
                    batteryLevel = saved.lastBatteryLevel,
                    batterySource = saved.batterySource,
                    rssi = saved.lastRssi,
                    manufacturer = saved.manufacturerName,
                    firmware = saved.firmwareRevision,
                    vendorId = saved.vendorId,
                    productId = saved.productId,
                    isBonded = true,
                    isPrimary = if (hasHidPrimary) false else saved.isPrimary,
                    lastSeenAt = saved.lastConnectedAt,
                )
            }
        }
        if (hasHidPrimary || anySavedPrimary) {
            val savedAddrs = savedDevices.map { it.address.uppercase() }.toSet()
            merged.forEach { (addr, state) ->
                val norm = addr.uppercase()
                if (norm !in savedAddrs) {
                    merged[addr] = state.copy(isPrimary = hasHidPrimary && norm == hidPrimary)
                }
            }
        }
        return merged.values.sortedWith(
            compareByDescending<LivePeripheralState> { it.isConnectedOrActive }
                .thenByDescending { it.isPrimary }
                .thenByDescending { it.isBonded }
                .thenByDescending { it.lastSeenAt }
        )
    }

    private data class CoreDataBundle(
        val caps: HardwareCapabilities,
        val mergedPeripherals: List<LivePeripheralState>,
        val telemetry: List<BatteryTelemetryEntity>,
        val presets: List<PointerPresetEntity>,
    )

    private data class RulesPrefsBundle(
        val mappings: List<ButtonMappingEntity>,
        val rules: List<AppProfileRuleEntity>,
        val prefs: UserPreferences,
        val activeCtx: ActiveProfileContext,
        val apps: List<InstalledAppInfo>,
    )

    private data class ServiceStatusBundle(
        val scanning: Boolean,
        val a11yConnected: Boolean,
        val lastAction: String?,
        val banner: String?,
    )

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NexusViewModel(container) as T
        }
    }
}
