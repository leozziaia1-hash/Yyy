package com.example

import com.example.bluetooth.ConnectionPhase
import com.example.bluetooth.HardwareCapabilities
import com.example.bluetooth.LivePeripheralState
import com.example.data.analytics.BatteryAnalyticsCalculator
import com.example.data.local.Converters
import com.example.data.model.BatterySource
import com.example.data.model.BatteryTelemetryEntity
import com.example.data.model.InputTrigger
import com.example.data.model.MappedAction
import com.example.data.model.PeripheralCategory
import com.example.data.model.PointerShape
import com.example.data.model.SmartMode
import com.example.data.model.TransportType
import com.example.data.repository.PeripheralRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `default pointer presets cover all five core pointer shapes`() {
        val presets = PeripheralRepository.defaultPointerPresets()
        assertEquals(5, presets.size)
        val shapes = presets.map { it.shape }.toSet()
        assertEquals(PointerShape.entries.toSet(), shapes)
        assertTrue(presets.all { it.isBuiltIn })
    }

    @Test
    fun `default button mappings wire side and gesture triggers`() {
        val mappings = PeripheralRepository.defaultButtonMappings()
        assertEquals(5, mappings.size)
        assertTrue(mappings.any { it.trigger == InputTrigger.SIDE_BACK && it.action == MappedAction.GLOBAL_BACK })
        assertTrue(mappings.any { it.trigger == InputTrigger.SIDE_FORWARD && it.action == MappedAction.GLOBAL_RECENTS })
        assertTrue(mappings.all { it.profileKey == "GLOBAL" && it.isEnabled })
    }

    @Test
    fun `live peripheral displayName prefers user alias over hardware name`() {
        val device = LivePeripheralState(
            address = "AA:BB:CC:DD:EE:FF",
            name = "Ratón Inalámbrico BT",
            alias = "Ratón Estudio",
            category = PeripheralCategory.MOUSE,
            transport = TransportType.BLE_HOGP,
            connectionPhase = ConnectionPhase.CONNECTED,
            batteryLevel = 84,
            batterySource = BatterySource.GATT_BAS,
        )
        assertEquals("Ratón Estudio", device.displayName)
        assertTrue(device.isConnectedOrActive)

        val noAlias = device.copy(alias = "   ", connectionPhase = ConnectionPhase.BONDED_IDLE)
        assertEquals("Ratón Inalámbrico BT", noAlias.displayName)
        assertFalse(noAlias.isConnectedOrActive)

        val inputAttachedOnly = noAlias.copy(isInputAttached = true)
        assertTrue(inputAttachedOnly.isConnectedOrActive)
    }

    @Test
    fun `room converters round-trip all peripheral enums safely`() {
        val converters = Converters()
        PeripheralCategory.entries.forEach { cat ->
            assertEquals(cat, converters.toCategory(converters.fromCategory(cat)))
        }
        TransportType.entries.forEach { t ->
            assertEquals(t, converters.toTransport(converters.fromTransport(t)))
        }
        BatterySource.entries.forEach { s ->
            assertEquals(s, converters.toBatterySource(converters.fromBatterySource(s)))
        }
        PointerShape.entries.forEach { p ->
            assertEquals(p, converters.toPointerShape(converters.fromPointerShape(p)))
        }
        InputTrigger.entries.forEach { trig ->
            assertEquals(trig, converters.toInputTrigger(converters.fromInputTrigger(trig)))
        }
        MappedAction.entries.forEach { act ->
            assertEquals(act, converters.toMappedAction(converters.fromMappedAction(act)))
        }
    }

    @Test
    fun `battery analytics estimates drain rate and remaining autonomy`() {
        val now = 1_700_000_000_000L
        val twoHoursAgo = now - 7_200_000L
        val samples = listOf(
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 90,
                source = BatterySource.GATT_BAS,
                timestamp = twoHoursAgo,
            ),
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 80,
                source = BatterySource.GATT_BAS,
                timestamp = now,
            ),
        )
        val summary = BatteryAnalyticsCalculator.compute(samples, 80)
        assertEquals(80, summary.currentLevel)
        assertEquals(80, summary.minObserved)
        assertEquals(90, summary.maxObserved)
        assertEquals(5.0f, summary.drainRatePerHour ?: 0f, 0.05f)
        assertEquals(16.0f, summary.estimatedHoursRemaining ?: 0f, 0.2f)
    }

    @Test
    fun `battery analytics returns null drain rate for flat or charging samples`() {
        val now = 1_700_000_000_000L
        val oneHourAgo = now - 3_600_000L

        val flatSamples = listOf(
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 85,
                source = BatterySource.GATT_BAS,
                timestamp = oneHourAgo,
            ),
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 85,
                source = BatterySource.GATT_BAS,
                timestamp = now,
            ),
        )
        val flatSummary = BatteryAnalyticsCalculator.compute(flatSamples, 85)
        assertNull(flatSummary.drainRatePerHour)
        assertNull(flatSummary.estimatedHoursRemaining)

        val chargingSamples = listOf(
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 60,
                source = BatterySource.GATT_BAS,
                timestamp = oneHourAgo,
            ),
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 85,
                source = BatterySource.GATT_BAS,
                timestamp = now,
            ),
        )
        val chargingSummary = BatteryAnalyticsCalculator.compute(chargingSamples, 85)
        assertNull(chargingSummary.drainRatePerHour)
        assertNull(chargingSummary.estimatedHoursRemaining)
    }

    @Test
    fun `smart modes reference valid built-in presets and non-empty mappings`() {
        val builtInIds = PeripheralRepository.defaultPointerPresets().map { it.id }.toSet()
        SmartMode.entries.forEach { mode ->
            assertTrue("SmartMode ${mode.name} preset missing", mode.recommendedPresetId in builtInIds)
            assertTrue("SmartMode ${mode.name} mappings empty", mode.mappings.isNotEmpty())
        }
    }

    @Test
    fun `battery analytics evaluates drain only since latest recharge peak`() {
        val t0 = 1_700_000_000_000L
        val oneHourMs = 3_600_000L
        val samples = listOf(
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 30,
                source = BatterySource.GATT_BAS,
                timestamp = t0,
            ),
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 100,
                source = BatterySource.GATT_BAS,
                timestamp = t0 + oneHourMs,
            ),
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 90,
                source = BatterySource.GATT_BAS,
                timestamp = t0 + 2 * oneHourMs,
            ),
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 80,
                source = BatterySource.GATT_BAS,
                timestamp = t0 + 3 * oneHourMs,
            ),
        )

        val summary = BatteryAnalyticsCalculator.compute(samples, 80)
        assertEquals(80, summary.currentLevel)
        assertEquals(80, summary.minObserved)
        assertEquals(100, summary.maxObserved)
        assertEquals(10.0f, summary.drainRatePerHour ?: 0f, 0.1f)
        assertEquals(8.0f, summary.estimatedHoursRemaining ?: 0f, 0.2f)
    }

    @Test
    fun `battery analytics returns null drain rate when latest segment is actively charging`() {
        val t0 = 1_700_000_000_000L
        val oneHourMs = 3_600_000L
        val samples = listOf(
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 90,
                source = BatterySource.GATT_BAS,
                timestamp = t0,
            ),
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 30,
                source = BatterySource.GATT_BAS,
                timestamp = t0 + oneHourMs,
            ),
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 60,
                source = BatterySource.GATT_BAS,
                timestamp = t0 + 2 * oneHourMs,
            ),
            BatteryTelemetryEntity(
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                batteryLevel = 85,
                source = BatterySource.GATT_BAS,
                timestamp = t0 + 3 * oneHourMs,
            ),
        )

        val summary = BatteryAnalyticsCalculator.compute(samples, 85)
        assertNull(summary.drainRatePerHour)
        assertNull(summary.estimatedHoursRemaining)
    }

    @Test
    fun `hardware capabilities tracks location requirement flag cleanly`() {
        val defaultCaps = HardwareCapabilities()
        assertTrue(defaultCaps.isLocationEnabledForScan)
        val locationBlocked = defaultCaps.copy(
            hasScanPermission = true,
            isBluetoothEnabled = true,
            isLocationEnabledForScan = false,
        )
        assertFalse(locationBlocked.isLocationEnabledForScan)
    }
}
