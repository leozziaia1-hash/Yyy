package com.example.bluetooth

import com.example.data.model.BatterySource
import com.example.data.model.PeripheralCategory
import com.example.data.model.TransportType

enum class ConnectionPhase(val labelEs: String) {
    CONNECTED("Conectado"),
    CONNECTING("Conectando…"),
    BONDED_IDLE("Vinculado (En espera)"),
    DISCOVERED("Detectado cerca"),
    DISCONNECTED("Desconectado"),
}

data class LivePeripheralState(
    val address: String,
    val name: String,
    val alias: String? = null,
    val category: PeripheralCategory = PeripheralCategory.MOUSE,
    val transport: TransportType = TransportType.DUAL,
    val connectionPhase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val isInputAttached: Boolean = false,
    val batteryLevel: Int? = null,
    val batterySource: BatterySource = BatterySource.NONE,
    val rssi: Int? = null,
    val linkLatencyMs: Long? = null,
    val inputCapabilitiesSummary: String? = null,
    val manufacturer: String? = null,
    val firmware: String? = null,
    val vendorId: Int? = null,
    val productId: Int? = null,
    val supportsGattBas: Boolean = false,
    val hasHogpService: Boolean = false,
    val isBonded: Boolean = false,
    val isPrimary: Boolean = false,
    val lastSeenAt: Long = System.currentTimeMillis(),
) {
    val displayName: String
        get() = alias?.takeIf { it.isNotBlank() } ?: name

    val isConnectedOrActive: Boolean
        get() = connectionPhase == ConnectionPhase.CONNECTED || isInputAttached
}

data class HardwareCapabilities(
    val hasBluetoothClassic: Boolean = false,
    val hasBle: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val hasScanPermission: Boolean = false,
    val hasConnectPermission: Boolean = false,
    val isLocationEnabledForScan: Boolean = true,
    val missingPermissions: List<String> = emptyList(),
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
)
