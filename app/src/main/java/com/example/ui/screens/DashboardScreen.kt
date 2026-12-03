package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.LaptopMac
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PresentToAll
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsBluetooth
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.LocationOff
import com.example.R
import com.example.bluetooth.ConnectionPhase
import com.example.bluetooth.LivePeripheralState
import com.example.data.model.PeripheralCategory
import com.example.data.model.SmartMode
import com.example.data.model.TransportType
import com.example.ui.components.AppleGroupedCard
import com.example.ui.components.AppleIconBadge
import com.example.ui.components.AppleSectionTitle
import com.example.ui.components.BatterySparklineCard
import com.example.ui.components.FindMyPeripheralDialog
import com.example.ui.components.PointerPreviewGlyph
import com.example.ui.components.RadialBatteryGauge
import com.example.ui.components.RssiSignalChip
import com.example.ui.components.batteryColorFor
import com.example.ui.components.categoryIconFor
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.NexusUiState

@Composable
fun DashboardScreen(
    uiState: NexusUiState,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onOpenSystemBluetoothSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onLaunchCompanionPairing: () -> Unit,
    onConnectPeripheral: (String) -> Unit,
    onDisconnectPeripheral: (String) -> Unit,
    onRefreshBattery: (String) -> Unit,
    onPingFindSignal: (String) -> Unit,
    onSetPrimary: (String) -> Unit,
    onRenamePeripheral: (String, String) -> Unit,
    onForgetPeripheral: (String) -> Unit,
    onToggleLaserMode: (Boolean) -> Unit,
    onApplySmartMode: (SmartMode) -> Unit,
    onOpenPointerStudio: () -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val telemetry = LocalTelemetryColors.current
    var selectedCategory by remember { mutableStateOf<PeripheralCategory?>(null) }
    var renameTarget by remember { mutableStateOf<LivePeripheralState?>(null) }
    var findTarget by remember { mutableStateOf<LivePeripheralState?>(null) }

    val filteredPeripherals = remember(uiState.peripherals, selectedCategory) {
        if (selectedCategory == null) {
            uiState.peripherals
        } else {
            uiState.peripherals.filter { it.category == selectedCategory }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Dispositivos",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (uiState.capabilities.isBluetoothEnabled) {
                            val activeCount = uiState.peripherals.count { it.isConnectedOrActive }
                            when {
                                uiState.peripherals.isEmpty() -> "Listo para conectar un ratón o accesorio"
                                activeCount > 0 -> "$activeCount conectado • ${uiState.peripherals.size} en lista"
                                else -> "${uiState.peripherals.size} guardados"
                            }
                        } else {
                            "Bluetooth apagado"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Surface(
                    onClick = onOpenSystemBluetoothSettings,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(0.75.dp, telemetry.glassHighlight),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("open_bt_settings_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.SettingsBluetooth,
                            contentDescription = "Abrir ajustes Bluetooth del sistema",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }

        if (!uiState.capabilities.hasScanPermission || !uiState.capabilities.hasConnectPermission) {
            item {
                PermissionWarningCard(
                    missingCount = uiState.capabilities.missingPermissions.size,
                    onGrantClick = onRequestPermissions,
                )
            }
        } else if (!uiState.capabilities.isBluetoothEnabled) {
            item {
                BluetoothDisabledCard(onEnableBluetooth = onEnableBluetooth)
            }
        } else if (!uiState.capabilities.isLocationEnabledForScan) {
            item {
                LocationDisabledCard(onOpenLocationSettings = onOpenLocationSettings)
            }
        }

        if (uiState.statusBanner != null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = uiState.statusBanner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismissBanner) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cerrar aviso",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }

        item {
            val primary = uiState.primaryPeripheral
            if (primary != null) {
                HeroPeripheralCard(
                    peripheral = primary,
                    uiState = uiState,
                    onConnect = { onConnectPeripheral(primary.address) },
                    onDisconnect = { onDisconnectPeripheral(primary.address) },
                    onRefreshBattery = { onRefreshBattery(primary.address) },
                    onFindPeripheral = { findTarget = primary },
                    onToggleLaser = {
                        val laserEffective = uiState.isAccessibilityServiceEnabled &&
                            (uiState.activeProfileContext.laserModeActive ||
                                (uiState.preferences.hybridOverlayEnabled && uiState.preferences.activeLaserMode))
                        onToggleLaserMode(!laserEffective)
                    },
                    onOpenPointerStudio = onOpenPointerStudio,
                )
            } else {
                HeroEmptyPeripheralCard(
                    isScanning = uiState.isScanning,
                    onStartScan = onStartScan,
                    onLaunchCompanion = onLaunchCompanionPairing,
                )
            }
        }

        item {
            SmartModesGrid(
                activeMode = uiState.activeSmartMode,
                onSelectMode = onApplySmartMode,
            )
        }

        if (uiState.primaryPeripheral != null && uiState.telemetryHistory.isNotEmpty()) {
            item {
                BatterySparklineCard(
                    samples = uiState.telemetryHistory,
                    analytics = uiState.batteryAnalytics,
                )
            }
        }

        item {
            AppleGroupedCard {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { if (uiState.isScanning) onStopScan() else onStartScan() },
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("scan_ble_button"),
                        ) {
                            Icon(
                                imageVector = if (uiState.isScanning) Icons.Default.Close else Icons.AutoMirrored.Filled.BluetoothSearching,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (uiState.isScanning) "Detener" else "Buscar cerca")
                        }

                        OutlinedButton(
                            onClick = onLaunchCompanionPairing,
                            shape = CircleShape,
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("companion_pair_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddLink,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Conectar nuevo")
                        }
                    }

                    AnimatedVisibility(visible = uiState.isScanning) {
                        Column {
                            Spacer(modifier = Modifier.height(12.dp))
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape),
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Buscando ratones y accesorios cercanos…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    shape = CircleShape,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    label = { Text("Todos (${uiState.peripherals.size})") },
                    modifier = Modifier.testTag("filter_all"),
                )
                PeripheralCategory.entries.forEach { cat ->
                    val count = uiState.peripherals.count { it.category == cat }
                    if (count > 0 || cat == PeripheralCategory.MOUSE) {
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = {
                                selectedCategory = if (selectedCategory == cat) null else cat
                            },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            label = { Text("${cat.labelEs} ($count)") },
                            leadingIcon = {
                                Icon(
                                    imageVector = categoryIconFor(cat),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            modifier = Modifier.testTag("filter_${cat.name.lowercase()}"),
                        )
                    }
                }
            }
        }

        if (filteredPeripherals.isEmpty()) {
            item {
                AppleGroupedCard(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AppleIconBadge(
                            icon = Icons.Default.Bluetooth,
                            tint = MaterialTheme.colorScheme.primary,
                            size = 48.dp,
                            iconSize = 24.dp,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Sin accesorios en esta lista",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Enciende tu ratón en modo emparejamiento y pulsa Buscar cerca o Conectar nuevo.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(filteredPeripherals, key = { it.address }) { peripheral ->
                PeripheralInventoryCard(
                    peripheral = peripheral,
                    onConnect = { onConnectPeripheral(peripheral.address) },
                    onDisconnect = { onDisconnectPeripheral(peripheral.address) },
                    onRefreshBattery = { onRefreshBattery(peripheral.address) },
                    onFindPeripheral = { findTarget = peripheral },
                    onSetPrimary = { onSetPrimary(peripheral.address) },
                    onRenameClick = { renameTarget = peripheral },
                    onForgetClick = { onForgetPeripheral(peripheral.address) },
                )
            }
        }
    }

    findTarget?.let { target ->
        val latest = uiState.peripherals.firstOrNull { it.address == target.address } ?: target
        FindMyPeripheralDialog(
            peripheral = latest,
            onPingSignal = { onPingFindSignal(latest.address) },
            onDismiss = { findTarget = null },
        )
    }

    renameTarget?.let { target ->
        var aliasDraft by remember(target.address) { mutableStateOf(target.displayName) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Cambiar nombre") },
            text = {
                OutlinedTextField(
                    value = aliasDraft,
                    onValueChange = { aliasDraft = it },
                    label = { Text("Nombre del accesorio") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    onClick = {
                        onRenamePeripheral(target.address, aliasDraft.trim())
                        renameTarget = null
                    },
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancelar")
                }
            },
        )
    }
}

@Composable
private fun HeroPeripheralCard(
    peripheral: LivePeripheralState,
    uiState: NexusUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRefreshBattery: () -> Unit,
    onFindPeripheral: () -> Unit,
    onToggleLaser: () -> Unit,
    onOpenPointerStudio: () -> Unit,
) {
    val telemetry = LocalTelemetryColors.current
    val activePreset = uiState.activeProfileContext.activePreset
    val borderColor = if (peripheral.isConnectedOrActive) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
    } else {
        telemetry.glassHighlight
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hero_peripheral_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, borderColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            if (peripheral.isConnectedOrActive) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            } else {
                                Color.Transparent
                            },
                            Color.Transparent,
                        ),
                    ),
                ),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        AppleIconBadge(
                            icon = categoryIconFor(peripheral.category),
                            tint = MaterialTheme.colorScheme.primary,
                            size = 42.dp,
                            iconSize = 22.dp,
                            contentDescription = peripheral.category.labelEs,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = peripheral.displayName,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = when {
                                    peripheral.address.startsWith("HID-") -> "${peripheral.category.labelEs} • Conectado por USB / HID"
                                    peripheral.isInputAttached -> "${peripheral.category.labelEs} • Listo para usar"
                                    else -> "${peripheral.category.labelEs} • ${peripheral.connectionPhase.labelEs}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (peripheral.isConnectedOrActive) telemetry.batteryOptimal else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    RssiSignalChip(rssi = peripheral.rssi)
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadialBatteryGauge(
                        batteryLevel = peripheral.batteryLevel,
                        batterySource = peripheral.batterySource,
                        size = 130.dp,
                    )

                    Spacer(modifier = Modifier.width(16.dp))

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatusInfoRow(
                            label = "Conexión",
                            value = when (peripheral.transport) {
                                TransportType.BLE_HOGP -> "Rápida (BLE)"
                                TransportType.CLASSIC_HID -> "Bluetooth"
                                TransportType.DUAL -> "Dual"
                            },
                            highlight = false,
                        )
                        if (peripheral.linkLatencyMs != null) {
                            val responseLabel = when {
                                peripheral.linkLatencyMs <= 35L -> "Instantánea"
                                peripheral.linkLatencyMs <= 80L -> "Normal"
                                else -> "Lenta"
                            }
                            StatusInfoRow(
                                label = "Respuesta",
                                value = responseLabel,
                                highlight = peripheral.linkLatencyMs <= 35L,
                            )
                        } else if (!peripheral.manufacturer.isNullOrBlank()) {
                            StatusInfoRow(
                                label = "Marca",
                                value = peripheral.manufacturer,
                                highlight = false,
                            )
                        }

                        Surface(
                            onClick = onOpenPointerStudio,
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.75.dp, telemetry.glassHighlight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("hero_active_pointer_chip"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PointerPreviewGlyph(preset = activePreset, size = 26.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Puntero",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = activePreset.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                val isSyntheticHid = peripheral.address.startsWith("HID-")
                val isConnecting = peripheral.connectionPhase == ConnectionPhase.CONNECTING
                val laserActive = uiState.isAccessibilityServiceEnabled &&
                    (uiState.activeProfileContext.laserModeActive ||
                        (uiState.preferences.hybridOverlayEnabled && uiState.preferences.activeLaserMode))

                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val useStackedControls = maxWidth < 344.dp
                    if (useStackedControls) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HeroPrimaryActionControl(
                                isSyntheticHid = isSyntheticHid,
                                isConnectedOrActive = peripheral.isConnectedOrActive,
                                isConnecting = isConnecting,
                                onConnect = onConnect,
                                onDisconnect = onDisconnect,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (!isSyntheticHid) {
                                    ControlTileButton(
                                        icon = Icons.Default.Refresh,
                                        label = "Batería",
                                        active = false,
                                        activeColor = MaterialTheme.colorScheme.primary,
                                        onClick = onRefreshBattery,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("hero_refresh_battery_button"),
                                    )
                                }
                                ControlTileButton(
                                    icon = Icons.Default.Radar,
                                    label = "Buscar",
                                    active = false,
                                    activeColor = MaterialTheme.colorScheme.primary,
                                    onClick = onFindPeripheral,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hero_find_mouse_button"),
                                )
                                ControlTileButton(
                                    icon = Icons.Default.FlashOn,
                                    label = "Láser",
                                    active = laserActive,
                                    activeColor = telemetry.laserViolet,
                                    onClick = onToggleLaser,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hero_laser_toggle_button"),
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HeroPrimaryActionControl(
                                isSyntheticHid = isSyntheticHid,
                                isConnectedOrActive = peripheral.isConnectedOrActive,
                                isConnecting = isConnecting,
                                onConnect = onConnect,
                                onDisconnect = onDisconnect,
                                modifier = Modifier.weight(1f),
                            )
                            if (!isSyntheticHid) {
                                ControlTileButton(
                                    icon = Icons.Default.Refresh,
                                    label = "Batería",
                                    active = false,
                                    activeColor = MaterialTheme.colorScheme.primary,
                                    onClick = onRefreshBattery,
                                    modifier = Modifier.testTag("hero_refresh_battery_button"),
                                )
                            }
                            ControlTileButton(
                                icon = Icons.Default.Radar,
                                label = "Buscar",
                                active = false,
                                activeColor = MaterialTheme.colorScheme.primary,
                                onClick = onFindPeripheral,
                                modifier = Modifier.testTag("hero_find_mouse_button"),
                            )
                            ControlTileButton(
                                icon = Icons.Default.FlashOn,
                                label = "Láser",
                                active = laserActive,
                                activeColor = telemetry.laserViolet,
                                onClick = onToggleLaser,
                                modifier = Modifier.testTag("hero_laser_toggle_button"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroPrimaryActionControl(
    isSyntheticHid: Boolean,
    isConnectedOrActive: Boolean,
    isConnecting: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val telemetry = LocalTelemetryColors.current
    if (isSyntheticHid) {
        Surface(
            shape = CircleShape,
            color = telemetry.batteryOptimal.copy(alpha = 0.14f),
            modifier = modifier
                .height(48.dp)
                .testTag("hero_hid_status_pill"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = telemetry.batteryOptimal,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Activo por USB",
                    style = MaterialTheme.typography.labelLarge,
                    color = telemetry.batteryOptimal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    } else {
        Button(
            onClick = { if (isConnectedOrActive) onDisconnect() else onConnect() },
            enabled = !isConnecting,
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            colors = if (isConnectedOrActive) {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                ButtonDefaults.buttonColors()
            },
            modifier = modifier
                .height(48.dp)
                .testTag("hero_connect_toggle_button"),
        ) {
            Icon(
                imageVector = if (isConnectedOrActive) Icons.Default.LinkOff else Icons.Default.BluetoothConnected,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = when {
                    isConnectedOrActive -> "Desconectar"
                    isConnecting -> "Conectando…"
                    else -> "Conectar"
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ControlTileButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (active) activeColor.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            0.75.dp,
            if (active) activeColor.copy(alpha = 0.6f) else LocalTelemetryColors.current.glassHighlight,
        ),
        modifier = modifier
            .widthIn(min = 52.dp)
            .height(48.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeColor else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroEmptyPeripheralCard(
    isScanning: Boolean,
    onStartScan: () -> Unit,
    onLaunchCompanion: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, LocalTelemetryColors.current.glassHighlight),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(158.dp),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_peripheral_hero),
                    contentDescription = stringResource(id = R.string.hero_banner_desc),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                                ),
                            ),
                        ),
                )
            }
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Conecta tu ratón inalámbrico",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Consulta su batería en tiempo real y cambia el puntero y botones en segundos.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onStartScan,
                        enabled = !isScanning,
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("empty_start_scan_button"),
                    ) {
                        Text(if (isScanning) "Buscando…" else "Buscar cerca")
                    }
                    OutlinedButton(
                        onClick = onLaunchCompanion,
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("empty_companion_button"),
                    ) {
                        Text("Conectar nuevo")
                    }
                }
            }
        }
    }
}

@Composable
private fun PeripheralInventoryCard(
    peripheral: LivePeripheralState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRefreshBattery: () -> Unit,
    onFindPeripheral: () -> Unit,
    onSetPrimary: () -> Unit,
    onRenameClick: () -> Unit,
    onForgetClick: () -> Unit,
) {
    val telemetry = LocalTelemetryColors.current
    val battColor = batteryColorFor(peripheral.batteryLevel)
    val isSyntheticHid = peripheral.address.startsWith("HID-")
    var optionsExpanded by remember { mutableStateOf(false) }

    AppleGroupedCard(
        modifier = Modifier.testTag("peripheral_card_${peripheral.address}"),
        borderColor = if (peripheral.isPrimary) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        } else {
            telemetry.glassHighlight
        },
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppleIconBadge(
                    icon = categoryIconFor(peripheral.category),
                    tint = if (peripheral.isConnectedOrActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 40.dp,
                    iconSize = 20.dp,
                    contentDescription = peripheral.category.labelEs,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = peripheral.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (peripheral.isPrimary) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = "Principal",
                                tint = telemetry.batteryMedium,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        if (peripheral.isConnectedOrActive) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Conectado",
                                tint = telemetry.batteryOptimal,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    Text(
                        text = if (isSyntheticHid) {
                            "${peripheral.category.labelEs} • Conectado por USB / HID"
                        } else {
                            "${peripheral.category.labelEs} • ${peripheral.connectionPhase.labelEs}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = peripheral.batteryLevel?.let { "$it%" } ?: "--%",
                        style = MaterialTheme.typography.titleMedium,
                        color = battColor,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = when {
                            peripheral.rssi == null -> when (peripheral.transport) {
                                TransportType.BLE_HOGP -> "Rápida"
                                TransportType.CLASSIC_HID -> "Bluetooth"
                                TransportType.DUAL -> "Dual"
                            }
                            peripheral.rssi >= -60 -> "Muy cerca"
                            peripheral.rssi >= -76 -> "Cerca"
                            else -> "Lejos"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = onFindPeripheral,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Radar,
                                contentDescription = "Buscar dispositivo",
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Buscar", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    Box {
                        Surface(
                            onClick = { optionsExpanded = true },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.MoreHoriz,
                                    contentDescription = "Más opciones",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = optionsExpanded,
                            onDismissRequest = { optionsExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (peripheral.isPrimary) "Ya es principal" else "Fijar como principal") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (peripheral.isPrimary) Icons.Default.Star else Icons.Outlined.StarBorder,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    onSetPrimary()
                                    optionsExpanded = false
                                },
                            )
                            if (!isSyntheticHid) {
                                DropdownMenuItem(
                                    text = { Text("Actualizar batería") },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                    onClick = {
                                        onRefreshBattery()
                                        optionsExpanded = false
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Cambiar nombre") },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                onClick = {
                                    onRenameClick()
                                    optionsExpanded = false
                                },
                            )
                            if (!isSyntheticHid) {
                                DropdownMenuItem(
                                    text = { Text("Olvidar dispositivo", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        onForgetClick()
                                        optionsExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }

                if (isSyntheticHid) {
                    Surface(
                        shape = CircleShape,
                        color = telemetry.batteryOptimal.copy(alpha = 0.14f),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = "En uso",
                                style = MaterialTheme.typography.labelLarge,
                                color = telemetry.batteryOptimal,
                            )
                        }
                    }
                } else {
                    val isConnecting = peripheral.connectionPhase == ConnectionPhase.CONNECTING
                    Button(
                        onClick = { if (peripheral.isConnectedOrActive) onDisconnect() else onConnect() },
                        enabled = !isConnecting,
                        shape = CircleShape,
                        colors = if (peripheral.isConnectedOrActive) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        modifier = Modifier.testTag("connect_btn_${peripheral.address}"),
                    ) {
                        Text(
                            when {
                                peripheral.isConnectedOrActive -> "Desconectar"
                                isConnecting -> "Conectando…"
                                else -> "Conectar"
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusInfoRow(
    label: String,
    value: String,
    highlight: Boolean,
) {
    val telemetry = LocalTelemetryColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = if (highlight) telemetry.batteryOptimal else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PermissionWarningCard(
    missingCount: Int,
    onGrantClick: () -> Unit,
) {
    AppleGroupedCard(
        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.4f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleIconBadge(
                icon = Icons.Default.BluetoothDisabled,
                tint = MaterialTheme.colorScheme.error,
                contentDescription = "Permisos Bluetooth requeridos",
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Permiso de Bluetooth",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = "Faltan $missingCount permisos para detectar tu ratón y ver su batería.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onGrantClick,
                shape = CircleShape,
                modifier = Modifier.testTag("grant_bt_permissions_button"),
            ) {
                Text("Permitir")
            }
        }
    }
}

@Composable
private fun BluetoothDisabledCard(onEnableBluetooth: () -> Unit) {
    AppleGroupedCard(
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleIconBadge(
                icon = Icons.Default.BluetoothDisabled,
                tint = MaterialTheme.colorScheme.primary,
                contentDescription = "Bluetooth desactivado",
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bluetooth apagado",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Enciéndelo para conectar tu ratón y ver su batería.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onEnableBluetooth,
                shape = CircleShape,
                modifier = Modifier.testTag("enable_bluetooth_button"),
            ) {
                Text("Activar")
            }
        }
    }
}

@Composable
private fun LocationDisabledCard(onOpenLocationSettings: () -> Unit) {
    AppleGroupedCard(
        borderColor = LocalTelemetryColors.current.batteryMedium.copy(alpha = 0.55f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleIconBadge(
                icon = Icons.Default.LocationOff,
                tint = LocalTelemetryColors.current.batteryMedium,
                contentDescription = "Ubicación del sistema requerida para escaneo BLE",
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Ubicación desactivada",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "En esta versión de Android, la ubicación del sistema debe estar activa para buscar ratones cercanos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onOpenLocationSettings,
                shape = CircleShape,
                modifier = Modifier.testTag("enable_location_button"),
            ) {
                Text("Activar")
            }
        }
    }
}

@Composable
private fun SmartModesGrid(
    activeMode: SmartMode?,
    onSelectMode: (SmartMode) -> Unit,
) {
    val telemetry = LocalTelemetryColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppleSectionTitle(
            title = "Modos en 1 toque",
            subtitle = "Configura puntero y botones al instante",
        )

        val rows = SmartMode.entries.chunked(2)
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { mode ->
                    val isSelected = activeMode == mode
                    val (icon, tint) = when (mode) {
                        SmartMode.OFFICE -> Icons.Default.LaptopMac to MaterialTheme.colorScheme.primary
                        SmartMode.PRESENTATION -> Icons.Default.PresentToAll to telemetry.laserViolet
                        SmartMode.SOFA_MEDIA -> Icons.Default.PlayCircle to telemetry.batteryOptimal
                        SmartMode.HIGH_VISIBILITY -> Icons.Default.Visibility to telemetry.batteryMedium
                    }
                    Surface(
                        onClick = { onSelectMode(mode) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 0.75.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else telemetry.glassHighlight,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("smart_mode_${mode.name.lowercase()}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppleIconBadge(
                                icon = icon,
                                tint = tint,
                                size = 34.dp,
                                iconSize = 18.dp,
                                contentDescription = mode.title,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = mode.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = mode.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
