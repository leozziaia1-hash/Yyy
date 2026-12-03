package com.example.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class PeripheralCategory(val labelEs: String) {
    MOUSE("Ratón"),
    KEYBOARD("Teclado"),
    GAMEPAD("Gamepad"),
    STYLUS("Stylus"),
    COMBO("HID Combo"),
}

enum class TransportType(val labelEs: String) {
    BLE_HOGP("BLE HOGP"),
    CLASSIC_HID("HID Clásico"),
    DUAL("Modo Dual"),
}

enum class BatterySource(val labelEs: String) {
    GATT_BAS("BLE GATT 0x180F"),
    SYSTEM_BROADCAST("Sistema HID"),
    INPUT_METADATA("Android BT Meta"),
    NONE("No reportada"),
}

enum class PointerShape(val labelEs: String) {
    TACTICAL_ARROW("Flecha Táctica"),
    PRECISION_RETICLE("Retícula Precisión"),
    MINIMAL_RING("Anillo Minimal"),
    LASER_PRESENTER("Puntero Láser"),
    HIGH_CONTRAST_HAND("Alto Contraste"),
}

enum class InputTrigger(val labelEs: String, val shortHint: String) {
    MIDDLE_CLICK("Clic Central (Rueda)", "Botón 3"),
    SIDE_BACK("Botón Lateral Atrás", "Botón 4"),
    SIDE_FORWARD("Botón Lateral Adelante", "Botón 5"),
    GESTURE_SWIPE_LEFT("Gesto Arrastre Izquierda", "Arrastre ←"),
    GESTURE_SWIPE_RIGHT("Gesto Arrastre Derecha", "Arrastre →"),
    GESTURE_SWIPE_UP("Gesto Arrastre Arriba", "Arrastre ↑"),
    GESTURE_SWIPE_DOWN("Gesto Arrastre Abajo", "Arrastre ↓"),
    LONG_PRESS_SECONDARY("Clic Derecho Sostenido", "Hold Sec."),
}

enum class MappedAction(val labelEs: String) {
    GLOBAL_BACK("Atrás del sistema"),
    GLOBAL_HOME("Ir al Inicio"),
    GLOBAL_RECENTS("Apps recientes"),
    NOTIFICATIONS_SHADE("Panel de notificaciones"),
    SPLIT_SCREEN("Pantalla dividida"),
    LOCK_SCREEN("Bloquear pantalla"),
    SCREENSHOT("Captura de pantalla"),
    MEDIA_PLAY_PAUSE("Play / Pausa multimedia"),
    VOLUME_UP("Subir volumen"),
    VOLUME_DOWN("Bajar volumen"),
    TOGGLE_LASER_OVERLAY("Alternar Modo Láser"),
    TOGGLE_SPOTLIGHT("Alternar Foco Spotlight"),
    NEXT_POINTER_PRESET("Siguiente puntero"),
    CUSTOM_SWIPE_UP("Desplazar página arriba"),
    CUSTOM_SWIPE_DOWN("Desplazar página abajo"),
    SCROLL_PAGE_TOP("Ir al inicio (Doble gesto)"),
    LAUNCH_APP("Abrir aplicación rápida"),
}

@Entity(tableName = "peripheral_devices")
data class PeripheralDeviceEntity(
    @PrimaryKey val address: String,
    val name: String,
    val alias: String? = null,
    val category: PeripheralCategory = PeripheralCategory.MOUSE,
    val transport: TransportType = TransportType.DUAL,
    val vendorId: Int? = null,
    val productId: Int? = null,
    val manufacturerName: String? = null,
    val firmwareRevision: String? = null,
    val lastBatteryLevel: Int? = null,
    val batterySource: BatterySource = BatterySource.NONE,
    val lastRssi: Int? = null,
    val isPrimary: Boolean = false,
    val autoConnect: Boolean = true,
    val lastConnectedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "battery_telemetry",
    foreignKeys = [
        ForeignKey(
            entity = PeripheralDeviceEntity::class,
            parentColumns = ["address"],
            childColumns = ["deviceAddress"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("deviceAddress"), Index("timestamp")],
)
data class BatteryTelemetryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceAddress: String,
    val batteryLevel: Int,
    val source: BatterySource,
    val rssi: Int? = null,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "pointer_presets")
data class PointerPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val shape: PointerShape,
    val colorArgb: Long,
    val scale: Float = 1.0f,
    val hotspotXRatio: Float = 0.2f,
    val hotspotYRatio: Float = 0.2f,
    val haloIntensity: Float = 0.4f,
    val clickRippleEnabled: Boolean = true,
    val isBuiltIn: Boolean = false,
)

@Entity(
    tableName = "button_mappings",
    indices = [Index("profileKey", "trigger", unique = true)],
)
data class ButtonMappingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileKey: String = "GLOBAL",
    val trigger: InputTrigger,
    val action: MappedAction,
    val targetAppPackage: String? = null,
    val isEnabled: Boolean = true,
)

@Entity(
    tableName = "app_profile_rules",
    indices = [Index("packageName", unique = true)],
)
data class AppProfileRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appDisplayName: String,
    val pointerPresetId: Long,
    val sensitivityMultiplier: Float = 1.0f,
    val reverseScroll: Boolean = false,
    val laserModeEnabled: Boolean = false,
    val isEnabled: Boolean = true,
)

data class UserPreferences(
    val hybridOverlayEnabled: Boolean = false,
    val accessibilityDisclosureAccepted: Boolean = false,
    val lowBatteryThreshold: Int = 20,
    val lowBatteryAlertsEnabled: Boolean = true,
    val activePointerPresetId: Long = 1L,
    val activeLaserMode: Boolean = false,
    val activeSpotlightMode: Boolean = false,
    val darkThemeEnabled: Boolean = true,
    val backgroundTelemetryEnabled: Boolean = false,
    val activeSmartModeName: String? = null,
    val forgottenAddresses: Set<String> = emptySet(),
    val preferredHidPrimary: String? = null,
    val hidAliases: Map<String, String> = emptyMap(),
)
