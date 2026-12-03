package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.AppleDivider
import com.example.ui.components.AppleGroupedCard
import com.example.ui.components.AppleIconBadge
import com.example.ui.components.AppleSectionTitle
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.NexusUiState
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    uiState: NexusUiState,
    onToggleLowBatteryAlerts: (Boolean) -> Unit,
    onChangeLowBatteryThreshold: (Int) -> Unit,
    onToggleBackgroundTelemetry: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onRequestAccessibilitySetup: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onExportProfiles: () -> Unit,
    onImportProfiles: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val telemetry = LocalTelemetryColors.current
    val prefs = uiState.preferences

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Column {
                Text(
                    text = "Ajustes",
                    style = MaterialTheme.typography.headlineLarge,
                )
                Text(
                    text = "Bluetooth, alertas de batería y copia local.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppleSectionTitle(title = "Bluetooth y Estado")
                AppleGroupedCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppleIconBadge(
                                icon = Icons.Default.Bluetooth,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Estado del teléfono",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        DiagnosticRow("Bluetooth del teléfono", if (uiState.capabilities.isBluetoothEnabled) "Encendido" else "Apagado")
                        DiagnosticRow("Bluetooth estándar", if (uiState.capabilities.hasBluetoothClassic) "Disponible" else "No soportado")
                        DiagnosticRow("Bluetooth de bajo consumo", if (uiState.capabilities.hasBle) "Disponible" else "No soportado")
                        DiagnosticRow("Ayuda Visual y Botones", if (uiState.isAccessibilityServiceEnabled) "Activo" else "Desactivado")

                        Spacer(modifier = Modifier.height(2.dp))
                        OutlinedButton(
                            onClick = onOpenBluetoothSettings,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Text("Abrir Ajustes Bluetooth")
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppleSectionTitle(title = "Batería y Notificaciones")
                AppleGroupedCard {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        var draftThreshold by remember(prefs.lowBatteryThreshold) {
                            mutableFloatStateOf(prefs.lowBatteryThreshold.toFloat())
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppleIconBadge(
                                icon = Icons.Default.BatteryAlert,
                                tint = telemetry.batteryMedium,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Alertas de batería baja", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Avisar por debajo del ${draftThreshold.roundToInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = prefs.lowBatteryAlertsEnabled,
                                onCheckedChange = onToggleLowBatteryAlerts,
                                modifier = Modifier.testTag("low_battery_alerts_switch"),
                            )
                        }
                        Slider(
                            value = draftThreshold,
                            onValueChange = { draftThreshold = it },
                            onValueChangeFinished = {
                                onChangeLowBatteryThreshold(draftThreshold.roundToInt())
                            },
                            valueRange = 5f..50f,
                            enabled = prefs.lowBatteryAlertsEnabled,
                        )
                    }

                    AppleDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleIconBadge(
                            icon = Icons.Default.NotificationsActive,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Mostrar en notificaciones", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Mantiene la batería visible al salir de la app",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = prefs.backgroundTelemetryEnabled,
                            onCheckedChange = onToggleBackgroundTelemetry,
                            modifier = Modifier.testTag("background_telemetry_switch"),
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppleSectionTitle(title = "Copia de Seguridad")
                AppleGroupedCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Guarda o restaura tus punteros, botones y reglas en tu teléfono.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onExportProfiles,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_profiles_button"),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Guardar copia")
                            }
                            OutlinedButton(
                                onClick = onImportProfiles,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("import_profiles_button"),
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Restaurar")
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppleSectionTitle(title = "Apariencia y Permisos")
                AppleGroupedCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleIconBadge(
                            icon = Icons.Default.AccessibilityNew,
                            tint = telemetry.laserViolet,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ayuda Visual y Cambio por App", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (uiState.isAccessibilityServiceEnabled) "Activado" else "Desactivado",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = onRequestAccessibilitySetup,
                            shape = CircleShape,
                        ) {
                            Text(if (uiState.isAccessibilityServiceEnabled) "Ajustes" else "Activar")
                        }
                    }

                    AppleDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleIconBadge(
                            icon = Icons.Default.DarkMode,
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Modo Oscuro", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Negro OLED y tonos oscuros",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = prefs.darkThemeEnabled,
                            onCheckedChange = onToggleDarkTheme,
                            modifier = Modifier.testTag("dark_theme_switch"),
                        )
                    }
                }
            }
        }

        item {
            AppleGroupedCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    AppleIconBadge(
                        icon = Icons.Default.PrivacyTip,
                        tint = telemetry.batteryOptimal,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("Privacidad 100 % local", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Tus dispositivos, batería, punteros y reglas se guardan solo en tu teléfono, sin cuentas ni servidores externos.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
