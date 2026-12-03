package com.example.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.example.data.model.BatterySource
import com.example.data.model.PeripheralCategory
import com.example.data.model.PeripheralDeviceEntity
import com.example.data.model.TransportType
import com.example.data.repository.PeripheralRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class BluetoothPeripheralEngine(
    private val context: Context,
    private val repository: PeripheralRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter
    private val inputManager =
        context.getSystemService(Context.INPUT_SERVICE) as? InputManager
    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _capabilities = MutableStateFlow(evaluateCapabilities())
    val capabilities: StateFlow<HardwareCapabilities> = _capabilities.asStateFlow()

    private val _livePeripherals = MutableStateFlow<Map<String, LivePeripheralState>>(emptyMap())
    val livePeripherals: StateFlow<Map<String, LivePeripheralState>> = _livePeripherals.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val activeGattConnections = ConcurrentHashMap<String, BluetoothGatt>()
    private val connectingGattConnections = ConcurrentHashMap<String, BluetoothGatt>()
    private val activeGattCallbacks = ConcurrentHashMap<String, BluetoothGattCallback>()
    private val pendingLatencyPings = ConcurrentHashMap<String, Long>()
    private val aclConnectedAddresses = ConcurrentHashMap.newKeySet<String>()
    private val gattQueueLock = Any()
    private val gattOpQueues = HashMap<String, ArrayDeque<GattOp>>()
    private val gattBusyAddresses = HashSet<String>()
    private val gattTimeoutJobs = ConcurrentHashMap<String, Job>()
    private val gattConnectTimeoutJobs = ConcurrentHashMap<String, Job>()
    private val bondTimeoutJobs = ConcurrentHashMap<String, Job>()
    private val bondFallbackJobs = ConcurrentHashMap<String, Job>()

    private val forgottenAddresses = ConcurrentHashMap.newKeySet<String>()
    private val persistedStateHydrated = AtomicBoolean(false)
    private val customAliases = ConcurrentHashMap<String, String>()
    private val lastScanEmitMs = ConcurrentHashMap<String, Long>()
    private val receiversRegistered = AtomicBoolean(false)

    @Volatile
    private var preferredPrimaryAddress: String? = null
    @Volatile
    private var activeScanCallback: ScanCallback? = null
    private var scanTimeoutJob: Job? = null
    private var inventoryJob: Job? = null

    private sealed interface GattOp {
        data class EnableCccd(
            val characteristic: BluetoothGattCharacteristic,
            val descriptor: BluetoothGattDescriptor,
        ) : GattOp

        data class ReadChar(val characteristic: BluetoothGattCharacteristic) : GattOp
    }

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            syncAttachedInputDevices()
            probeAttachedInputBatteries()
        }

        override fun onInputDeviceRemoved(deviceId: Int) = syncAttachedInputDevices()
        override fun onInputDeviceChanged(deviceId: Int) = syncAttachedInputDevices()
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED,
                LocationManager.MODE_CHANGED_ACTION -> {
                    refreshCapabilitiesAndInventory()
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device = extractBluetoothDevice(intent) ?: return
                    val bondState = intent.getIntExtra(
                        BluetoothDevice.EXTRA_BOND_STATE,
                        BluetoothDevice.BOND_NONE,
                    )
                    val addr = device.address.uppercase(Locale.ROOT)
                    if (bondState == BluetoothDevice.BOND_BONDED &&
                        (isLikelyHidDevice(device) || _livePeripherals.value.containsKey(addr))
                    ) {
                        bondTimeoutJobs.remove(addr)?.cancel()
                        bondFallbackJobs.remove(addr)?.cancel()
                        unforgetAddress(addr)
                        upsertLiveDeviceFromBt(device, ConnectionPhase.BONDED_IDLE)
                        connectToPeripheral(addr)
                    } else if (bondState == BluetoothDevice.BOND_NONE) {
                        bondTimeoutJobs.remove(addr)?.cancel()
                        bondFallbackJobs.remove(addr)?.cancel()
                        _livePeripherals.update { current ->
                            val existing = current[addr] ?: return@update current
                            current + (addr to existing.copy(
                                isBonded = false,
                                connectionPhase = ConnectionPhase.DISCONNECTED,
                            ))
                        }
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractBluetoothDevice(intent) ?: return
                    val addr = device.address.uppercase(Locale.ROOT)
                    aclConnectedAddresses.add(addr)
                    if (addr !in forgottenAddresses &&
                        (isLikelyHidDevice(device) || _livePeripherals.value.containsKey(addr))
                    ) {
                        upsertLiveDeviceFromBt(device, ConnectionPhase.CONNECTED)
                        readSystemBatteryAndProbeGatt(device, autoConnectIfNeeded = true)
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractBluetoothDevice(intent) ?: return
                    val addr = device.address.uppercase(Locale.ROOT)
                    aclConnectedAddresses.remove(addr)
                    _livePeripherals.update { current ->
                        val existing = current[addr] ?: return@update current
                        current + (addr to existing.copy(
                            connectionPhase = if (existing.isBonded) ConnectionPhase.BONDED_IDLE else ConnectionPhase.DISCONNECTED,
                        ))
                    }
                    syncAttachedInputDevices()
                }
                ACTION_BATTERY_LEVEL_CHANGED -> {
                    val device = extractBluetoothDevice(intent) ?: return
                    val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                    if (level in 0..100) {
                        val addr = device.address.uppercase(Locale.ROOT)
                        if (addr !in forgottenAddresses &&
                            (isLikelyHidDevice(device) || _livePeripherals.value.containsKey(addr))
                        ) {
                            upsertLiveDeviceFromBt(device, ConnectionPhase.CONNECTED)
                            updateBatteryReading(addr, level, BatterySource.SYSTEM_BROADCAST, null)
                        }
                    }
                }
            }
        }
    }

    @Synchronized
    fun startMonitoring() {
        if (receiversRegistered.compareAndSet(false, true)) {
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(LocationManager.MODE_CHANGED_ACTION)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(ACTION_BATTERY_LEVEL_CHANGED)
            }
            ContextCompat.registerReceiver(
                context,
                bluetoothReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            inputManager?.registerInputDeviceListener(inputDeviceListener, mainHandler)
        }
        refreshCapabilitiesAndInventory()
    }

    @Synchronized
    fun stopMonitoring() {
        stopBleScan()
        if (receiversRegistered.compareAndSet(true, false)) {
            runCatching { context.unregisterReceiver(bluetoothReceiver) }
            runCatching { inputManager?.unregisterInputDeviceListener(inputDeviceListener) }
        }
        (activeGattConnections.keys + connectingGattConnections.keys).toSet().forEach { addr ->
            closeGattForAddress(addr)
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun evaluateCapabilities(): HardwareCapabilities {
        val pm = context.packageManager
        val hasClassic = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)
        val hasBle = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        val missing = requiredRuntimePermissions().filter { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }
        val hasScan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_SCAN,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        }
        val hasConnect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val locationOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            true
        } else {
            locationManager?.let { LocationManagerCompat.isLocationEnabled(it) } ?: true
        }
        val enabled = runCatching { bluetoothAdapter?.isEnabled == true }.getOrDefault(false)
        return HardwareCapabilities(
            hasBluetoothClassic = hasClassic,
            hasBle = hasBle,
            isBluetoothEnabled = enabled,
            hasScanPermission = hasScan,
            hasConnectPermission = hasConnect,
            isLocationEnabledForScan = locationOk,
            missingPermissions = missing,
        )
    }

    @SuppressLint("MissingPermission")
    fun refreshCapabilitiesAndInventory() {
        val caps = evaluateCapabilities()
        _capabilities.value = caps
        if (!caps.isBluetoothEnabled || !caps.hasConnectPermission) {
            inventoryJob?.cancel()
            aclConnectedAddresses.clear()
            (activeGattConnections.keys + connectingGattConnections.keys).toSet().forEach { closeGattForAddress(it) }
            _livePeripherals.update { current ->
                current.mapValues { (addr, state) ->
                    if (BluetoothAdapter.checkBluetoothAddress(addr)) {
                        state.copy(
                            connectionPhase = if (state.isBonded) ConnectionPhase.BONDED_IDLE else ConnectionPhase.DISCONNECTED,
                        )
                    } else {
                        state
                    }
                }
            }
            if (!persistedStateHydrated.get()) {
                scope.launch {
                    hydratePersistedStateOnce()
                    syncAttachedInputDevices()
                }
            } else {
                syncAttachedInputDevices()
            }
            return
        }

        inventoryJob?.cancel()
        inventoryJob = scope.launch {
            hydratePersistedStateOnce()
            val savedDevices = runCatching {
                repository.devices.first()
            }.getOrDefault(emptyList())
            val savedByAddress = savedDevices.associateBy { it.address.uppercase(Locale.ROOT) }

            val bonded = runCatching { bluetoothAdapter?.bondedDevices.orEmpty() }.getOrDefault(emptySet())
            val connectedGattDevices = runCatching {
                bluetoothManager?.getConnectedDevices(BluetoothProfile.GATT).orEmpty()
            }.getOrDefault(emptyList()).map { it.address.uppercase(Locale.ROOT) }.toSet()

            bonded.forEach { device ->
                val addr = device.address.uppercase(Locale.ROOT)
                if (addr in forgottenAddresses) return@forEach
                val savedEntity = savedByAddress[addr]
                val isExplicitlySaved = savedEntity != null
                if (!isExplicitlySaved && !isLikelyHidDevice(device) && !_livePeripherals.value.containsKey(addr)) {
                    return@forEach
                }

                val isGattConnected = addr in connectedGattDevices || activeGattConnections.containsKey(addr)
                val isAclConnected = (addr in aclConnectedAddresses) || isDeviceAclConnected(device)
                val phase = if (isGattConnected || isAclConnected) {
                    ConnectionPhase.CONNECTED
                } else if (connectingGattConnections.containsKey(addr)) {
                    ConnectionPhase.CONNECTING
                } else {
                    ConnectionPhase.BONDED_IDLE
                }
                upsertLiveDeviceFromBt(device, phase)
                if (savedEntity != null) {
                    _livePeripherals.update { current ->
                        val existing = current[addr] ?: return@update current
                        current + (addr to existing.copy(
                            alias = existing.alias ?: savedEntity.alias,
                            vendorId = existing.vendorId ?: savedEntity.vendorId,
                            productId = existing.productId ?: savedEntity.productId,
                            manufacturer = existing.manufacturer ?: savedEntity.manufacturerName,
                            firmware = existing.firmware ?: savedEntity.firmwareRevision,
                            batteryLevel = existing.batteryLevel ?: savedEntity.lastBatteryLevel,
                            batterySource = if (existing.batteryLevel != null) existing.batterySource else savedEntity.batterySource,
                        ))
                    }
                }
                readSystemBatteryAndProbeGatt(device, autoConnectIfNeeded = isAclConnected)
            }
            syncAttachedInputDevices()
            probeAttachedInputBatteries()
        }
    }

    @SuppressLint("MissingPermission")
    private fun probeAttachedInputBatteries() {
        val caps = evaluateCapabilities()
        if (!caps.isBluetoothEnabled || !caps.hasConnectPermission) return
        _livePeripherals.value.values
            .filter { state ->
                state.isInputAttached &&
                    state.batteryLevel == null &&
                    BluetoothAdapter.checkBluetoothAddress(state.address) &&
                    !activeGattConnections.containsKey(state.address) &&
                    !connectingGattConnections.containsKey(state.address)
            }
            .forEach { state ->
                val btDevice = runCatching { bluetoothAdapter?.getRemoteDevice(state.address) }.getOrNull()
                    ?: return@forEach
                readSystemBatteryAndProbeGatt(btDevice, autoConnectIfNeeded = true)
            }
    }

    @SuppressLint("MissingPermission")
    fun startBleScan(silent: Boolean = false) {
        val caps = evaluateCapabilities()
        _capabilities.value = caps
        if (!caps.isBluetoothEnabled) {
            if (!silent) _statusBanner.value = "Activa el Bluetooth del teléfono para buscar accesorios."
            return
        }
        if (!caps.hasScanPermission) {
            if (!silent) _statusBanner.value = "Se requiere permiso de dispositivos cercanos para buscar."
            return
        }
        if (!caps.isLocationEnabledForScan) {
            if (!silent) {
                _statusBanner.value = "En esta versión de Android debes activar la Ubicación del sistema para detectar accesorios BLE."
            }
            return
        }
        val scanner: BluetoothLeScanner? = bluetoothAdapter?.bluetoothLeScanner
        if (scanner == null) {
            if (!silent) _statusBanner.value = "El escáner BLE no está disponible en este dispositivo."
            return
        }

        if (_isScanning.value && silent) return
        stopBleScan()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach(::handleScanResult)
            }

            override fun onScanFailed(errorCode: Int) {
                stopBleScan(expectedCallback = this)
                if (!silent) {
                    _statusBanner.value = "No se pudo buscar cerca (código $errorCode)."
                }
            }
        }
        activeScanCallback = callback

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        runCatching {
            scanner.startScan(null, settings, callback)
            _isScanning.value = true
            scanTimeoutJob?.cancel()
            scanTimeoutJob = scope.launch {
                delay(12_000L)
                stopBleScan(expectedCallback = callback)
            }
        }.onFailure {
            stopBleScan(expectedCallback = callback)
            if (!silent) {
                _statusBanner.value = "No se pudo iniciar la búsqueda: ${it.localizedMessage ?: "error"}"
            }
        }
    }

    @Synchronized
    @SuppressLint("MissingPermission")
    fun stopBleScan(expectedCallback: ScanCallback? = null) {
        val cb = activeScanCallback ?: return
        if (expectedCallback != null && cb !== expectedCallback) return
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        activeScanCallback = null
        _isScanning.value = false
        runCatching {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb)
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleScanResult(result: ScanResult) {
        val device = result.device ?: return
        val serviceUuids = result.scanRecord?.serviceUuids.orEmpty()
        val hasHogp = serviceUuids.any { it.uuid == UUID_HID_SERVICE }
        val hasBas = serviceUuids.any { it.uuid == UUID_BATTERY_SERVICE }
        val bleAppearance = parseBleAppearance(result.scanRecord?.bytes)
        val appearanceCategory = categoryFromBleAppearance(bleAppearance)
        val deviceName = runCatching {
            device.name ?: result.scanRecord?.deviceName
        }.getOrNull()

        val inferredCategory = appearanceCategory ?: classifyPeripheral(device, deviceName, hasHogp)
        val btMajor = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
        val isBleHidAppearance = bleAppearance != null && (bleAppearance in 0x03C0..0x03DF)
        val isRelevantHid = hasHogp ||
            isBleHidAppearance ||
            btMajor == BluetoothClass.Device.Major.PERIPHERAL ||
            looksLikeHidName(deviceName)
        if (!isRelevantHid) return

        val addr = device.address.uppercase(Locale.ROOT)
        val nowMs = SystemClock.elapsedRealtime()
        val alreadyListed = _livePeripherals.value.containsKey(addr)
        val prevEmit = lastScanEmitMs[addr] ?: 0L
        if (alreadyListed && (nowMs - prevEmit) < 450L) {
            return
        }
        lastScanEmitMs[addr] = nowMs

        unforgetAddress(addr)
        val bonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        val transport = when {
            device.type == BluetoothDevice.DEVICE_TYPE_LE -> TransportType.BLE_HOGP
            device.type == BluetoothDevice.DEVICE_TYPE_CLASSIC -> TransportType.CLASSIC_HID
            else -> TransportType.DUAL
        }

        _livePeripherals.update { current ->
            val existing = current[addr]
            val phase = when {
                existing?.connectionPhase == ConnectionPhase.CONNECTED -> ConnectionPhase.CONNECTED
                existing?.connectionPhase == ConnectionPhase.CONNECTING -> ConnectionPhase.CONNECTING
                bonded -> ConnectionPhase.BONDED_IDLE
                else -> ConnectionPhase.DISCOVERED
            }
            val updated = (existing ?: LivePeripheralState(
                address = addr,
                name = deviceName ?: "Periférico BLE (${addr.takeLast(5)})",
            )).copy(
                name = deviceName ?: existing?.name ?: "Periférico BLE (${addr.takeLast(5)})",
                category = existing?.category ?: inferredCategory,
                transport = transport,
                connectionPhase = phase,
                rssi = result.rssi,
                supportsGattBas = (existing?.supportsGattBas == true) || hasBas,
                hasHogpService = (existing?.hasHogpService == true) || hasHogp || isBleHidAppearance,
                isBonded = bonded,
                lastSeenAt = System.currentTimeMillis(),
            )
            current + (addr to updated)
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToPeripheral(address: String) {
        val normalized = address.uppercase(Locale.ROOT)
        unforgetAddress(normalized)
        val caps = evaluateCapabilities()
        _capabilities.value = caps
        if (!caps.isBluetoothEnabled || !caps.hasConnectPermission) {
            _statusBanner.value = "Activa Bluetooth y otorga permisos de conexión para vincular."
            return
        }

        if (!BluetoothAdapter.checkBluetoothAddress(normalized)) {
            _statusBanner.value = "Este accesorio ya está gestionado por el controlador HID del sistema."
            return
        }

        val device = runCatching { bluetoothAdapter?.getRemoteDevice(normalized) }.getOrNull()
        if (device == null) {
            _statusBanner.value = "Dispositivo no encontrado en el adaptador Bluetooth."
            return
        }

        val deviceType = runCatching { device.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
        val bondState = runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE)

        if (deviceType == BluetoothDevice.DEVICE_TYPE_CLASSIC) {
            _livePeripherals.update { current ->
                val existing = current[normalized] ?: LivePeripheralState(
                    address = normalized,
                    name = runCatching { device.name }.getOrNull() ?: "Periférico $normalized",
                )
                val phase = if (isDeviceAclConnected(device) || existing.isInputAttached) {
                    ConnectionPhase.CONNECTED
                } else if (bondState == BluetoothDevice.BOND_BONDING) {
                    ConnectionPhase.CONNECTING
                } else if (bondState == BluetoothDevice.BOND_BONDED) {
                    ConnectionPhase.BONDED_IDLE
                } else {
                    ConnectionPhase.DISCONNECTED
                }
                current + (normalized to existing.copy(connectionPhase = phase))
            }
            if (bondState == BluetoothDevice.BOND_BONDING) {
                scheduleBondTimeout(normalized)
            } else if (bondState == BluetoothDevice.BOND_NONE) {
                _livePeripherals.update { current ->
                    val existing = current[normalized] ?: return@update current
                    current + (normalized to existing.copy(connectionPhase = ConnectionPhase.CONNECTING))
                }
                val startedBond = runCatching { device.createBond() }.getOrDefault(false)
                if (!startedBond) {
                    _livePeripherals.update { current ->
                        val existing = current[normalized] ?: return@update current
                        current + (normalized to existing.copy(connectionPhase = ConnectionPhase.DISCONNECTED))
                    }
                    _statusBanner.value = "Usa Ajustes Bluetooth o «Conectar nuevo» para emparejar este ratón clásico."
                } else {
                    scheduleBondTimeout(normalized)
                }
            } else if (isDeviceAclConnected(device)) {
                readSystemBatteryAndProbeGatt(device, autoConnectIfNeeded = false)
            } else {
                _statusBanner.value = "Ratón Bluetooth clásico emparejado: muévelo para activarlo o conéctalo en Ajustes Bluetooth."
            }
            return
        }

        _livePeripherals.update { current ->
            val existing = current[normalized] ?: LivePeripheralState(
                address = normalized,
                name = runCatching { device.name }.getOrNull() ?: "Periférico $normalized",
            )
            current + (normalized to existing.copy(connectionPhase = ConnectionPhase.CONNECTING))
        }

        if (bondState == BluetoothDevice.BOND_BONDING) {
            scheduleBondTimeout(normalized)
            return
        }
        if (bondState == BluetoothDevice.BOND_NONE) {
            val startedBond = runCatching { device.createBond() }.getOrDefault(false)
            if (startedBond) {
                scheduleBondTimeout(normalized)
                // Wait for ACTION_BOND_STATE_CHANGED(BOND_BONDED) before opening GATT so pairing isn't aborted,
                // with a 6s fallback in case the peripheral connects without classic bond broadcast.
                bondFallbackJobs.remove(normalized)?.cancel()
                bondFallbackJobs[normalized] = scope.launch {
                    try {
                        delay(6_000L)
                        val nowBonded = runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE)
                        if (nowBonded != BluetoothDevice.BOND_BONDING &&
                            !activeGattConnections.containsKey(normalized) &&
                            !connectingGattConnections.containsKey(normalized)
                        ) {
                            val currentPhase = _livePeripherals.value[normalized]?.connectionPhase
                            if (currentPhase == ConnectionPhase.CONNECTING) {
                                connectGattTelemetry(device)
                            }
                        }
                    } finally {
                        bondFallbackJobs.remove(normalized)
                    }
                }
                return
            }
        }

        connectGattTelemetry(device)
    }

    @SuppressLint("MissingPermission")
    fun disconnectPeripheral(address: String) {
        val normalized = address.uppercase(Locale.ROOT)
        bondTimeoutJobs.remove(normalized)?.cancel()
        bondFallbackJobs.remove(normalized)?.cancel()
        val wasGattConnected = activeGattConnections.containsKey(normalized)
        closeGattForAddress(normalized)

        val currentState = _livePeripherals.value[normalized]
        if (currentState?.isInputAttached == true) {
            _statusBanner.value = if (wasGattConnected) {
                "Telemetría cerrada. Para desconectar el ratón del sistema, desactívalo en Ajustes Bluetooth."
            } else {
                "Android gestiona la entrada HID desde el sistema: desconéctalo en Ajustes Bluetooth."
            }
        }

        _livePeripherals.update { current ->
            val existing = current[normalized] ?: return@update current
            val phase = when {
                existing.isInputAttached -> ConnectionPhase.CONNECTED
                existing.isBonded -> ConnectionPhase.BONDED_IDLE
                else -> ConnectionPhase.DISCONNECTED
            }
            current + (normalized to existing.copy(connectionPhase = phase))
        }
    }

    fun forgetPeripheral(address: String) {
        val normalized = address.uppercase(Locale.ROOT)
        forgottenAddresses.add(normalized)
        customAliases.remove(normalized)
        if (preferredPrimaryAddress == normalized) {
            preferredPrimaryAddress = null
        }
        bondTimeoutJobs.remove(normalized)?.cancel()
        bondFallbackJobs.remove(normalized)?.cancel()
        closeGattForAddress(normalized)
        _livePeripherals.update { current -> current - normalized }
        scope.launch {
            repository.addForgottenAddress(normalized)
            if (!BluetoothAdapter.checkBluetoothAddress(normalized)) {
                repository.setHidAlias(normalized, null)
                if (repository.userPreferences.first().preferredHidPrimary == normalized) {
                    repository.setPreferredHidPrimary(null)
                }
            }
            repository.removeDevice(normalized)
        }
    }

    fun updateAliasInMemory(address: String, alias: String?) {
        val normalized = address.uppercase(Locale.ROOT)
        val cleanAlias = alias?.takeIf { it.isNotBlank() }
        if (cleanAlias != null) {
            customAliases[normalized] = cleanAlias
        } else {
            customAliases.remove(normalized)
        }
        _livePeripherals.update { current ->
            val existing = current[normalized] ?: return@update current
            current + (normalized to existing.copy(alias = cleanAlias))
        }
        if (!BluetoothAdapter.checkBluetoothAddress(normalized)) {
            scope.launch { repository.setHidAlias(normalized, cleanAlias) }
        }
    }

    fun setPrimaryInMemory(address: String) {
        val normalized = address.uppercase(Locale.ROOT)
        preferredPrimaryAddress = normalized
        _livePeripherals.update { current ->
            current.mapValues { (key, value) ->
                value.copy(isPrimary = key == normalized)
            }
        }
        scope.launch {
            if (!BluetoothAdapter.checkBluetoothAddress(normalized)) {
                repository.setPreferredHidPrimary(normalized)
            } else {
                repository.setPreferredHidPrimary(null)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshBatteryNow(address: String) {
        val normalized = address.uppercase(Locale.ROOT)
        val gatt = activeGattConnections[normalized]
        if (gatt != null) {
            pendingLatencyPings[normalized] = SystemClock.elapsedRealtime()
            runCatching { gatt.readRemoteRssi() }
            val bas = gatt.getService(UUID_BATTERY_SERVICE)
            val char = bas?.getCharacteristic(UUID_BATTERY_LEVEL_CHAR)
            if (char != null) {
                enqueueGattOp(normalized, gatt, GattOp.ReadChar(char))
                return
            }
        }
        if (gatt == null && connectingGattConnections.containsKey(normalized)) {
            _statusBanner.value = "Conectando telemetría BLE… intenta de nuevo en unos segundos."
            return
        }
        val device = runCatching { bluetoothAdapter?.getRemoteDevice(normalized) }.getOrNull()
        if (device != null) {
            val sysBatt = readReflectiveBatteryLevel(device)
            readSystemBatteryAndProbeGatt(device, autoConnectIfNeeded = true)
            if (sysBatt !in 0..100) {
                if (gatt != null) {
                    _statusBanner.value = "Este accesorio BLE no expone lectura estándar de batería (GATT BAS)."
                } else if (device.type != BluetoothDevice.DEVICE_TYPE_LE &&
                    device.type != BluetoothDevice.DEVICE_TYPE_DUAL
                ) {
                    _statusBanner.value = "Este periférico Bluetooth clásico no reporta batería bajo demanda al sistema."
                }
            }
        } else {
            _statusBanner.value = "Este dispositivo USB/HID del sistema no expone batería por Bluetooth."
        }
    }

    @SuppressLint("MissingPermission")
    fun pingPeripheralSignal(address: String) {
        val normalized = address.uppercase(Locale.ROOT)
        val gatt = activeGattConnections[normalized]
        if (gatt != null) {
            pendingLatencyPings[normalized] = SystemClock.elapsedRealtime()
            runCatching { gatt.readRemoteRssi() }.onFailure {
                pendingLatencyPings.remove(normalized)
            }
        } else if (!connectingGattConnections.containsKey(normalized)) {
            val caps = evaluateCapabilities()
            if (caps.isBluetoothEnabled && caps.hasScanPermission && caps.isLocationEnabledForScan) {
                startBleScan(silent = true)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun measureLinkLatency(address: String) {
        val normalized = address.uppercase(Locale.ROOT)
        val gatt = activeGattConnections[normalized]
        if (gatt == null) {
            pingPeripheralSignal(normalized)
            return
        }
        pendingLatencyPings[normalized] = SystemClock.elapsedRealtime()
        val started = runCatching { gatt.readRemoteRssi() }.getOrDefault(false)
        if (!started) {
            pendingLatencyPings.remove(normalized)
            _statusBanner.value = "El adaptador no pudo medir la respuesta ahora."
        }
    }

    @SuppressLint("MissingPermission")
    fun requestCompanionPairing(
        onChooserReady: (IntentSender) -> Unit,
        onError: (String) -> Unit,
    ) {
        val cdm = context.getSystemService(Context.COMPANION_DEVICE_SERVICE) as? CompanionDeviceManager
        if (cdm == null) {
            onError("El selector de dispositivos no está disponible en este teléfono.")
            return
        }

        val leFilter = BluetoothLeDeviceFilter.Builder().build()
        val classicFilter = BluetoothDeviceFilter.Builder().build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(leFilter)
            .addDeviceFilter(classicFilter)
            .setSingleDevice(false)
            .build()

        val callback = object : CompanionDeviceManager.Callback() {
            @Deprecated("Deprecated in Java")
            override fun onDeviceFound(chooserLauncher: IntentSender) {
                onChooserReady(chooserLauncher)
            }

            override fun onAssociationPending(intentSender: IntentSender) {
                onChooserReady(intentSender)
            }

            override fun onFailure(error: CharSequence?) {
                onError(error?.toString() ?: "No se encontraron dispositivos cercanos.")
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                cdm.associate(request, ContextCompat.getMainExecutor(context), callback)
            } else {
                cdm.associate(request, callback, mainHandler)
            }
        }.onFailure {
            onError(it.localizedMessage ?: "Error al abrir selector de dispositivos")
        }
    }

    @SuppressLint("MissingPermission")
    fun handleCompanionResult(data: Intent?) {
        if (data == null) return
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            data.getParcelableExtra(CompanionDeviceManager.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            data.getParcelableExtra(CompanionDeviceManager.EXTRA_DEVICE)
        }
        if (device != null) {
            val addr = device.address.uppercase(Locale.ROOT)
            unforgetAddress(addr)
            upsertLiveDeviceFromBt(device, ConnectionPhase.CONNECTING, persistEvenIfUnbonded = true)
            connectToPeripheral(addr)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val assocInfo = data.getParcelableExtra(
                CompanionDeviceManager.EXTRA_ASSOCIATION,
                android.companion.AssociationInfo::class.java,
            )
            val mac = assocInfo?.deviceMacAddress?.toString()?.uppercase(Locale.ROOT)
            if (!mac.isNullOrBlank()) {
                unforgetAddress(mac)
                runCatching { bluetoothAdapter?.getRemoteDevice(mac) }.getOrNull()?.let { btDev ->
                    upsertLiveDeviceFromBt(btDev, ConnectionPhase.CONNECTING, persistEvenIfUnbonded = true)
                }
                connectToPeripheral(mac)
            }
        }
    }

    private suspend fun hydratePersistedStateOnce() {
        if (persistedStateHydrated.compareAndSet(false, true)) {
            val prefs = runCatching { repository.userPreferences.first() }.getOrNull()
            if (prefs != null) {
                prefs.forgottenAddresses.forEach { forgottenAddresses.add(it.uppercase(Locale.ROOT)) }
                prefs.hidAliases.forEach { (k, v) ->
                    val norm = k.uppercase(Locale.ROOT)
                    if (v.isNotBlank()) customAliases.putIfAbsent(norm, v)
                }
                if (preferredPrimaryAddress == null && !prefs.preferredHidPrimary.isNullOrBlank()) {
                    preferredPrimaryAddress = prefs.preferredHidPrimary.uppercase(Locale.ROOT)
                }
            }
        }
    }

    private fun unforgetAddress(addr: String) {
        if (forgottenAddresses.remove(addr)) {
            scope.launch { repository.removeForgottenAddress(addr) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun scheduleBondTimeout(addr: String) {
        bondTimeoutJobs.remove(addr)?.cancel()
        bondTimeoutJobs[addr] = scope.launch {
            delay(20_000L)
            bondTimeoutJobs.remove(addr)
            val device = runCatching { bluetoothAdapter?.getRemoteDevice(addr) }.getOrNull()
            val bondState = runCatching { device?.bondState }.getOrNull() ?: BluetoothDevice.BOND_NONE
            if (bondState != BluetoothDevice.BOND_BONDED && !activeGattConnections.containsKey(addr)) {
                _livePeripherals.update { current ->
                    val existing = current[addr] ?: return@update current
                    if (existing.connectionPhase == ConnectionPhase.CONNECTING) {
                        current + (addr to existing.copy(
                            isBonded = false,
                            connectionPhase = ConnectionPhase.DISCONNECTED,
                        ))
                    } else {
                        current
                    }
                }
                _statusBanner.value = "Emparejamiento sin respuesta. Acepta el aviso del sistema o usa Ajustes Bluetooth."
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGattForAddress(addr: String) {
        pendingLatencyPings.remove(addr)
        bondFallbackJobs.remove(addr)?.cancel()
        gattConnectTimeoutJobs.remove(addr)?.cancel()
        gattTimeoutJobs.remove(addr)?.cancel()
        activeGattCallbacks.remove(addr)
        synchronized(gattQueueLock) {
            gattOpQueues.remove(addr)
            gattBusyAddresses.remove(addr)
        }
        connectingGattConnections.remove(addr)?.let { gatt ->
            runCatching {
                gatt.disconnect()
                gatt.close()
            }
        }
        activeGattConnections.remove(addr)?.let { gatt ->
            runCatching {
                gatt.disconnect()
                gatt.close()
            }
        }
    }

    private fun enqueueGattOp(addr: String, gatt: BluetoothGatt, op: GattOp) {
        val nextToRun: GattOp?
        synchronized(gattQueueLock) {
            val queue = gattOpQueues.getOrPut(addr) { ArrayDeque() }
            queue.addLast(op)
            nextToRun = if (addr !in gattBusyAddresses) {
                gattBusyAddresses.add(addr)
                queue.pollFirst()
            } else {
                null
            }
        }
        if (nextToRun != null) {
            executeGattOp(addr, gatt, nextToRun)
        }
    }

    private fun advanceGattQueue(addr: String, gatt: BluetoothGatt) {
        gattTimeoutJobs.remove(addr)?.cancel()
        if (activeGattConnections[addr] !== gatt) {
            synchronized(gattQueueLock) {
                gattOpQueues.remove(addr)
                gattBusyAddresses.remove(addr)
            }
            return
        }
        val nextToRun: GattOp?
        synchronized(gattQueueLock) {
            val queue = gattOpQueues[addr]
            nextToRun = queue?.pollFirst()
            if (nextToRun == null) {
                gattBusyAddresses.remove(addr)
            }
        }
        if (nextToRun != null) {
            executeGattOp(addr, gatt, nextToRun)
        }
    }

    @SuppressLint("MissingPermission")
    private fun executeGattOp(addr: String, gatt: BluetoothGatt, op: GattOp) {
        gattTimeoutJobs.remove(addr)?.cancel()
        gattTimeoutJobs[addr] = scope.launch {
            delay(2_500L)
            if (activeGattConnections[addr] === gatt) {
                advanceGattQueue(addr, gatt)
            }
        }

        val dispatched = runCatching {
            when (op) {
                is GattOp.EnableCccd -> {
                    gatt.setCharacteristicNotification(op.characteristic, true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeDescriptor(
                            op.descriptor,
                            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE,
                        ) == BluetoothGatt.GATT_SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        op.descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        @Suppress("DEPRECATION")
                        gatt.writeDescriptor(op.descriptor)
                    }
                }
                is GattOp.ReadChar -> {
                    gatt.readCharacteristic(op.characteristic)
                }
            }
        }.getOrDefault(false)

        if (!dispatched) {
            advanceGattQueue(addr, gatt)
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectGattTelemetry(device: BluetoothDevice) {
        val addr = device.address.uppercase(Locale.ROOT)
        closeGattForAddress(addr)

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (activeGattCallbacks[addr] !== this) {
                    runCatching { gatt.close() }
                    return
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    bondTimeoutJobs.remove(addr)?.cancel()
                    bondFallbackJobs.remove(addr)?.cancel()
                    gattConnectTimeoutJobs.remove(addr)?.cancel()
                    connectingGattConnections.remove(addr, gatt)
                    activeGattConnections[addr] = gatt
                    _livePeripherals.update { current ->
                        val existing = current[addr] ?: return@update current
                        current + (addr to existing.copy(
                            connectionPhase = ConnectionPhase.CONNECTED,
                            lastSeenAt = System.currentTimeMillis(),
                        ))
                    }
                    persistDeviceSnapshot(addr)
                    runCatching { gatt.discoverServices() }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    gattConnectTimeoutJobs.remove(addr)?.cancel()
                    activeGattCallbacks.remove(addr, this)
                    connectingGattConnections.remove(addr, gatt)
                    activeGattConnections.remove(addr, gatt)
                    runCatching { gatt.close() }
                    val wasConnecting = _livePeripherals.value[addr]?.connectionPhase == ConnectionPhase.CONNECTING
                    gattTimeoutJobs.remove(addr)?.cancel()
                    synchronized(gattQueueLock) {
                        gattOpQueues.remove(addr)
                        gattBusyAddresses.remove(addr)
                    }
                    if (wasConnecting && status != BluetoothGatt.GATT_SUCCESS) {
                        _statusBanner.value = "Sin respuesta BLE directa (código $status). Si usa Bluetooth estándar, conéctalo desde Ajustes Bluetooth."
                    }
                    _livePeripherals.update { current ->
                        val existing = current[addr] ?: return@update current
                        val phase = when {
                            existing.isInputAttached -> ConnectionPhase.CONNECTED
                            existing.isBonded -> ConnectionPhase.BONDED_IDLE
                            else -> ConnectionPhase.DISCONNECTED
                        }
                        current + (addr to existing.copy(connectionPhase = phase))
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (activeGattCallbacks[addr] !== this) return
                runCatching { gatt.readRemoteRssi() }
                if (status != BluetoothGatt.GATT_SUCCESS) return
                val hasHogp = gatt.getService(UUID_HID_SERVICE) != null
                val basService = gatt.getService(UUID_BATTERY_SERVICE)
                val disService = gatt.getService(UUID_DEVICE_INFO_SERVICE)

                _livePeripherals.update { current ->
                    val existing = current[addr] ?: return@update current
                    current + (addr to existing.copy(
                        supportsGattBas = basService != null,
                        hasHogpService = hasHogp || existing.hasHogpService,
                        transport = if (hasHogp) TransportType.BLE_HOGP else existing.transport,
                    ))
                }

                val batteryChar = basService?.getCharacteristic(UUID_BATTERY_LEVEL_CHAR)
                if (batteryChar != null) {
                    val cccd = batteryChar.getDescriptor(UUID_CCCD)
                    if (cccd != null) {
                        enqueueGattOp(addr, gatt, GattOp.EnableCccd(batteryChar, cccd))
                    }
                    enqueueGattOp(addr, gatt, GattOp.ReadChar(batteryChar))
                }

                disService?.getCharacteristic(UUID_MANUFACTURER_NAME)?.let { mChar ->
                    enqueueGattOp(addr, gatt, GattOp.ReadChar(mChar))
                }
                disService?.getCharacteristic(UUID_FIRMWARE_REVISION)?.let { fwChar ->
                    enqueueGattOp(addr, gatt, GattOp.ReadChar(fwChar))
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                advanceGattQueue(addr, gatt)
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    @Suppress("DEPRECATION")
                    handleCharacteristicPayload(addr, characteristic.uuid, characteristic.value)
                }
                advanceGattQueue(addr, gatt)
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    handleCharacteristicPayload(addr, characteristic.uuid, value)
                }
                advanceGattQueue(addr, gatt)
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                @Suppress("DEPRECATION")
                handleCharacteristicPayload(addr, characteristic.uuid, characteristic.value)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                handleCharacteristicPayload(addr, characteristic.uuid, value)
            }

            override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    val sentAt = pendingLatencyPings.remove(addr)
                    val latencyMs = sentAt?.let { (SystemClock.elapsedRealtime() - it).coerceAtLeast(1L) }
                    _livePeripherals.update { current ->
                        val existing = current[addr] ?: return@update current
                        current + (addr to existing.copy(
                            rssi = rssi,
                            linkLatencyMs = latencyMs ?: existing.linkLatencyMs,
                            lastSeenAt = System.currentTimeMillis(),
                        ))
                    }
                } else {
                    pendingLatencyPings.remove(addr)
                }
            }
        }

        activeGattCallbacks[addr] = callback
        val gatt = runCatching {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull()

        if (gatt == null) {
            activeGattCallbacks.remove(addr, callback)
            _statusBanner.value = "No se pudo abrir la conexión BLE directa. Intenta conectarlo desde Ajustes Bluetooth."
            _livePeripherals.update { current ->
                val existing = current[addr] ?: return@update current
                val phase = when {
                    existing.isInputAttached -> ConnectionPhase.CONNECTED
                    existing.isBonded -> ConnectionPhase.BONDED_IDLE
                    else -> ConnectionPhase.DISCONNECTED
                }
                current + (addr to existing.copy(connectionPhase = phase))
            }
        } else if (activeGattCallbacks[addr] === callback) {
            if (!activeGattConnections.containsKey(addr)) {
                connectingGattConnections[addr] = gatt
                gattConnectTimeoutJobs.remove(addr)?.cancel()
                gattConnectTimeoutJobs[addr] = scope.launch {
                    delay(14_000L)
                    if (activeGattCallbacks[addr] === callback &&
                        !activeGattConnections.containsKey(addr) &&
                        _livePeripherals.value[addr]?.connectionPhase == ConnectionPhase.CONNECTING
                    ) {
                        closeGattForAddress(addr)
                        _livePeripherals.update { current ->
                            val existing = current[addr] ?: return@update current
                            val phase = when {
                                existing.isInputAttached -> ConnectionPhase.CONNECTED
                                existing.isBonded -> ConnectionPhase.BONDED_IDLE
                                else -> ConnectionPhase.DISCONNECTED
                            }
                            current + (addr to existing.copy(connectionPhase = phase))
                        }
                        _statusBanner.value = "Sin respuesta al conectar. Verifica que el ratón esté encendido y cerca."
                    }
                }
            }
        } else {
            runCatching { gatt.close() }
        }
    }

    private fun handleCharacteristicPayload(address: String, uuid: UUID, value: ByteArray?) {
        if (value == null || value.isEmpty()) return
        when (uuid) {
            UUID_BATTERY_LEVEL_CHAR -> {
                val level = value[0].toInt() and 0xFF
                if (level in 0..100) {
                    val rssi = _livePeripherals.value[address]?.rssi
                    updateBatteryReading(address, level, BatterySource.GATT_BAS, rssi)
                }
            }
            UUID_MANUFACTURER_NAME -> {
                val manufacturer = value.decodeToString().replace("\u0000", "").trim()
                if (manufacturer.isNotBlank()) {
                    _livePeripherals.update { current ->
                        val existing = current[address] ?: return@update current
                        current + (address to existing.copy(manufacturer = manufacturer))
                    }
                    persistDeviceSnapshot(address)
                }
            }
            UUID_FIRMWARE_REVISION -> {
                val fw = value.decodeToString().replace("\u0000", "").trim()
                if (fw.isNotBlank()) {
                    _livePeripherals.update { current ->
                        val existing = current[address] ?: return@update current
                        current + (address to existing.copy(firmware = fw))
                    }
                    persistDeviceSnapshot(address)
                }
            }
        }
    }

    private fun updateBatteryReading(
        address: String,
        level: Int,
        source: BatterySource,
        rssi: Int?,
    ) {
        _livePeripherals.update { current ->
            val existing = current[address] ?: return@update current
            current + (address to existing.copy(
                batteryLevel = level,
                batterySource = source,
                rssi = rssi ?: existing.rssi,
                lastSeenAt = System.currentTimeMillis(),
            ))
        }
        scope.launch {
            persistDeviceSnapshotSync(address)
            repository.recordBatterySample(address, level, source, rssi)
        }
    }

    @SuppressLint("MissingPermission")
    private fun readSystemBatteryAndProbeGatt(
        device: BluetoothDevice,
        autoConnectIfNeeded: Boolean = false,
    ) {
        val addr = device.address.uppercase(Locale.ROOT)
        val systemBattery = readReflectiveBatteryLevel(device)
        if (systemBattery in 0..100) {
            updateBatteryReading(addr, systemBattery, BatterySource.INPUT_METADATA, null)
        }
        if (autoConnectIfNeeded &&
            !activeGattConnections.containsKey(addr) &&
            !connectingGattConnections.containsKey(addr)
        ) {
            if (device.type == BluetoothDevice.DEVICE_TYPE_LE || device.type == BluetoothDevice.DEVICE_TYPE_DUAL) {
                connectGattTelemetry(device)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun upsertLiveDeviceFromBt(
        device: BluetoothDevice,
        phase: ConnectionPhase,
        persistEvenIfUnbonded: Boolean = false,
    ) {
        val addr = device.address.uppercase(Locale.ROOT)
        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "Periférico ${addr.takeLast(5)}"
        val bonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        val category = classifyPeripheral(device, name, false)
        val transport = when (runCatching { device.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)) {
            BluetoothDevice.DEVICE_TYPE_LE -> TransportType.BLE_HOGP
            BluetoothDevice.DEVICE_TYPE_CLASSIC -> TransportType.CLASSIC_HID
            else -> TransportType.DUAL
        }

        _livePeripherals.update { current ->
            val existing = current[addr]
            val merged = (existing ?: LivePeripheralState(address = addr, name = name)).copy(
                name = name,
                category = existing?.category ?: category,
                transport = transport,
                connectionPhase = when {
                    existing?.connectionPhase == ConnectionPhase.CONNECTED -> ConnectionPhase.CONNECTED
                    existing?.connectionPhase == ConnectionPhase.CONNECTING && phase == ConnectionPhase.BONDED_IDLE ->
                        ConnectionPhase.CONNECTING
                    else -> phase
                },
                isBonded = bonded,
                lastSeenAt = System.currentTimeMillis(),
            )
            current + (addr to merged)
        }
        if (bonded || persistEvenIfUnbonded) {
            persistDeviceSnapshot(addr)
        }
    }

    @SuppressLint("MissingPermission")
    private fun syncAttachedInputDevices() {
        val manager = inputManager ?: return
        val externalInputs = manager.inputDeviceIds.toList().mapNotNull { id ->
            manager.getInputDevice(id)
        }.filter { dev ->
            !dev.isVirtual && dev.isExternalHid()
        }

        _livePeripherals.update { current ->
            val updated = current.toMutableMap()
            val btEnabled = runCatching { bluetoothAdapter?.isEnabled == true }.getOrDefault(false)
            // Remove stale synthetic HID- entries so unplugged USB mice or out-of-order BT attachments never linger
            updated.keys.removeAll { it.startsWith("HID-") }
            updated.forEach { (key, value) ->
                val btDevice = runCatching { bluetoothAdapter?.getRemoteDevice(key) }.getOrNull()
                val stillConnected = activeGattConnections.containsKey(key) ||
                    (key in aclConnectedAddresses) ||
                    (btDevice != null && isDeviceAclConnected(btDevice))
                updated[key] = value.copy(
                    isInputAttached = false,
                    connectionPhase = when {
                        stillConnected -> value.connectionPhase
                        btEnabled && value.connectionPhase == ConnectionPhase.CONNECTING -> ConnectionPhase.CONNECTING
                        value.isBonded -> ConnectionPhase.BONDED_IDLE
                        else -> ConnectionPhase.DISCONNECTED
                    },
                )
            }

            externalInputs.forEach { inputDev ->
                val category = inputDev.toPeripheralCategory()
                val inputNameNorm = normalizeName(inputDev.name)
                val inputTokens = extractDistinctiveTokens(inputDev.name)
                val matchedEntry = updated.entries.firstOrNull { (_, state) ->
                    val stateNameNorm = normalizeName(state.name)
                    val vidPidMatch = state.vendorId != null &&
                        state.vendorId == inputDev.vendorId &&
                        state.productId == inputDev.productId
                    val tokenOverlap = inputTokens.isNotEmpty() &&
                        extractDistinctiveTokens(state.name).any { it in inputTokens }
                    val nameMatch = inputNameNorm.isNotBlank() && stateNameNorm.isNotBlank() && (
                        stateNameNorm == inputNameNorm ||
                            (stateNameNorm.length >= 4 && inputNameNorm.contains(stateNameNorm)) ||
                            (inputNameNorm.length >= 4 && stateNameNorm.contains(inputNameNorm)) ||
                            tokenOverlap
                        )
                    vidPidMatch || nameMatch
                } ?: updated.entries.singleOrNull { (_, state) ->
                    !state.isInputAttached &&
                        state.connectionPhase == ConnectionPhase.CONNECTED &&
                        state.category == category &&
                        state.vendorId == null &&
                        BluetoothAdapter.checkBluetoothAddress(state.address)
                }

                val capsSummary = inputDev.buildCapabilitiesSummary()
                if (matchedEntry != null) {
                    val prev = matchedEntry.value
                    updated[matchedEntry.key] = prev.copy(
                        isInputAttached = true,
                        connectionPhase = ConnectionPhase.CONNECTED,
                        category = category,
                        inputCapabilitiesSummary = capsSummary,
                        vendorId = inputDev.vendorId,
                        productId = inputDev.productId,
                        lastSeenAt = System.currentTimeMillis(),
                    )
                } else {
                    val syntheticKey = "HID-${inputDev.vendorId.toString(16).uppercase(Locale.ROOT)}:${inputDev.productId.toString(16).uppercase(Locale.ROOT)}"
                    if (syntheticKey !in forgottenAddresses) {
                        updated[syntheticKey] = LivePeripheralState(
                            address = syntheticKey,
                            name = inputDev.name ?: "Periférico HID Activo",
                            alias = customAliases[syntheticKey],
                            category = category,
                            transport = TransportType.CLASSIC_HID,
                            connectionPhase = ConnectionPhase.CONNECTED,
                            isInputAttached = true,
                            inputCapabilitiesSummary = capsSummary,
                            vendorId = inputDev.vendorId,
                            productId = inputDev.productId,
                            isBonded = true,
                            isPrimary = preferredPrimaryAddress == syntheticKey,
                            lastSeenAt = System.currentTimeMillis(),
                        )
                    }
                }
            }
            updated
        }
    }

    private fun normalizeName(raw: String?): String =
        raw.orEmpty().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")

    private fun extractDistinctiveTokens(raw: String?): Set<String> {
        val genericTokens = setOf(
            "mouse", "raton", "ratón", "keyboard", "teclado", "gamepad", "controller",
            "stylus", "pen", "bluetooth", "wireless", "hid", "device", "periferico",
            "periférico", "bt", "ble", "usb", "receiver", "dongle",
        )
        return raw.orEmpty()
            .lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in genericTokens }
            .toSet()
    }

    @SuppressLint("MissingPermission")
    private fun isLikelyHidDevice(device: BluetoothDevice): Boolean {
        val btClass = runCatching { device.bluetoothClass }.getOrNull()
        val major = btClass?.majorDeviceClass
        if (major == BluetoothClass.Device.Major.PERIPHERAL) {
            return true
        }
        val uuids = runCatching { device.uuids }.getOrNull()
        if (uuids?.any { it.uuid == UUID_HID_SERVICE || it.uuid == UUID_CLASSIC_HID } == true) {
            return true
        }
        val name = runCatching { device.name }.getOrNull()
        if (looksLikeHidName(name)) {
            return true
        }
        return false
    }

    private fun persistDeviceSnapshot(address: String) {
        scope.launch { persistDeviceSnapshotSync(address) }
    }

    private suspend fun persistDeviceSnapshotSync(address: String) {
        if (address in forgottenAddresses) return
        val state = _livePeripherals.value[address] ?: return
        repository.upsertDevice(
            PeripheralDeviceEntity(
                address = state.address,
                name = state.name,
                alias = state.alias,
                category = state.category,
                transport = state.transport,
                vendorId = state.vendorId,
                productId = state.productId,
                manufacturerName = state.manufacturer,
                firmwareRevision = state.firmware,
                lastBatteryLevel = state.batteryLevel,
                batterySource = state.batterySource,
                lastRssi = state.rssi,
                isPrimary = state.isPrimary,
                lastConnectedAt = state.lastSeenAt,
            )
        )
        if (address in forgottenAddresses) {
            repository.removeDevice(address)
        }
    }

    @SuppressLint("MissingPermission")
    private fun classifyPeripheral(
        device: BluetoothDevice,
        name: String?,
        hasHogp: Boolean,
    ): PeripheralCategory {
        val btClass = runCatching { device.bluetoothClass }.getOrNull()
        val deviceClass = btClass?.deviceClass ?: 0
        val major = btClass?.majorDeviceClass ?: 0
        if (major == BluetoothClass.Device.Major.PERIPHERAL) {
            return when (deviceClass and 0x05C0) {
                0x0580 -> PeripheralCategory.MOUSE
                0x0540 -> PeripheralCategory.KEYBOARD
                0x05C0 -> PeripheralCategory.COMBO
                else -> when (deviceClass and 0x050C) {
                    0x0504, 0x0508 -> PeripheralCategory.GAMEPAD
                    else -> PeripheralCategory.MOUSE
                }
            }
        }
        val lower = name?.lowercase(Locale.ROOT).orEmpty()
        return when {
            "mouse" in lower || "raton" in lower || "ratón" in lower || "mx master" in lower || "mx anywhere" in lower || "trackball" in lower -> PeripheralCategory.MOUSE
            "key" in lower || "teclado" in lower || "k380" in lower -> PeripheralCategory.KEYBOARD
            "pad" in lower || "controller" in lower || "xbox" in lower || "dualsense" in lower -> PeripheralCategory.GAMEPAD
            "pen" in lower || "stylus" in lower || "pencil" in lower -> PeripheralCategory.STYLUS
            hasHogp -> PeripheralCategory.MOUSE
            else -> PeripheralCategory.COMBO
        }
    }

    private fun looksLikeHidName(name: String?): Boolean {
        val lower = name?.lowercase(Locale.ROOT) ?: return false
        return listOf(
            "mouse", "raton", "ratón", "trackball", "logi", "mx ", "pebble",
            "viper", "deathadder", "aerox", "keyboard", "teclado", "k380",
            "gamepad", "controller", "xbox", "dualsense", "stylus", "pen", "hid"
        ).any { it in lower }
    }

    private fun parseBleAppearance(rawBytes: ByteArray?): Int? {
        if (rawBytes == null) return null
        var idx = 0
        while (idx < rawBytes.size) {
            val length = rawBytes[idx].toInt() and 0xFF
            if (length == 0 || idx + length >= rawBytes.size) break
            val type = rawBytes[idx + 1].toInt() and 0xFF
            if (type == 0x19 && length >= 3) {
                val lo = rawBytes[idx + 2].toInt() and 0xFF
                val hi = rawBytes[idx + 3].toInt() and 0xFF
                return (hi shl 8) or lo
            }
            idx += length + 1
        }
        return null
    }

    private fun categoryFromBleAppearance(appearance: Int?): PeripheralCategory? = when (appearance) {
        0x03C2, 0x03C9 -> PeripheralCategory.MOUSE
        0x03C1 -> PeripheralCategory.KEYBOARD
        0x03C3, 0x03C4 -> PeripheralCategory.GAMEPAD
        0x03C5, 0x03C6 -> PeripheralCategory.STYLUS
        0x03C0 -> PeripheralCategory.COMBO
        else -> null
    }

    private fun InputDevice.isExternalHid(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !isExternal) {
            return false
        }
        if (vendorId == 0 && productId == 0) {
            return false
        }
        val s = sources
        val isMouse = (s and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
        val isKeyboard = (s and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD &&
            keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        val isGamepad = (s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        val isStylus = (s and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS
        return isMouse || isKeyboard || isGamepad || isStylus
    }

    private fun InputDevice.buildCapabilitiesSummary(): String {
        val axes = motionRanges.size
        val hasVScroll = getMotionRange(android.view.MotionEvent.AXIS_VSCROLL) != null
        val hasHScroll = getMotionRange(android.view.MotionEvent.AXIS_HSCROLL) != null
        val vidPid = "VID:%04X PID:%04X".format(vendorId, productId)
        val scrollTag = when {
            hasVScroll && hasHScroll -> "Scroll V+H"
            hasVScroll -> "Scroll V"
            else -> "Ejes:$axes"
        }
        return "$vidPid • $scrollTag"
    }

    private fun InputDevice.toPeripheralCategory(): PeripheralCategory {
        val s = sources
        return when {
            (s and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE -> PeripheralCategory.MOUSE
            (s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK -> PeripheralCategory.GAMEPAD
            (s and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS -> PeripheralCategory.STYLUS
            else -> PeripheralCategory.KEYBOARD
        }
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    private fun isDeviceAclConnected(device: BluetoothDevice): Boolean =
        runCatching {
            val method = BluetoothDevice::class.java.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)

    private fun readReflectiveBatteryLevel(device: BluetoothDevice): Int =
        runCatching {
            val method = BluetoothDevice::class.java.getMethod("getBatteryLevel")
            method.invoke(device) as? Int ?: -1
        }.getOrDefault(-1)

    companion object {
        private const val ACTION_BATTERY_LEVEL_CHANGED =
            "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        private const val EXTRA_BATTERY_LEVEL =
            "android.bluetooth.device.extra.BATTERY_LEVEL"

        val UUID_BATTERY_SERVICE: UUID = UUID.fromString("0000180F-0000-1000-8000-00805f9b34fb")
        val UUID_BATTERY_LEVEL_CHAR: UUID = UUID.fromString("00002A19-0000-1000-8000-00805f9b34fb")
        val UUID_HID_SERVICE: UUID = UUID.fromString("00001812-0000-1000-8000-00805f9b34fb")
        val UUID_CLASSIC_HID: UUID = UUID.fromString("00001124-0000-1000-8000-00805f9b34fb")
        val UUID_DEVICE_INFO_SERVICE: UUID = UUID.fromString("0000180A-0000-1000-8000-00805f9b34fb")
        val UUID_MANUFACTURER_NAME: UUID = UUID.fromString("00002A29-0000-1000-8000-00805f9b34fb")
        val UUID_FIRMWARE_REVISION: UUID = UUID.fromString("00002A26-0000-1000-8000-00805f9b34fb")
        val UUID_CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        fun requiredRuntimePermissions(): List<String> = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(android.Manifest.permission.BLUETOOTH_SCAN)
                add(android.Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(android.Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
    }
}
