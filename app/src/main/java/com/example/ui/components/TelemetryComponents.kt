package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.bluetooth.LivePeripheralState
import com.example.data.model.BatterySource
import com.example.data.model.BatteryTelemetryEntity
import com.example.data.model.PeripheralCategory
import com.example.data.model.PointerPresetEntity
import com.example.data.model.PointerShape
import com.example.ui.theme.LocalTelemetryColors
import kotlinx.coroutines.delay

@Composable
fun batteryColorFor(level: Int?): Color {
    val telemetry = LocalTelemetryColors.current
    return when {
        level == null -> MaterialTheme.colorScheme.onSurfaceVariant
        level <= 20 -> telemetry.batteryCritical
        level <= 50 -> telemetry.batteryMedium
        else -> telemetry.batteryOptimal
    }
}

fun categoryIconFor(category: PeripheralCategory): ImageVector = when (category) {
    PeripheralCategory.MOUSE -> Icons.Default.Mouse
    PeripheralCategory.KEYBOARD -> Icons.Default.Keyboard
    PeripheralCategory.GAMEPAD -> Icons.Default.Gamepad
    PeripheralCategory.STYLUS -> Icons.Default.Edit
    PeripheralCategory.COMBO -> Icons.Default.DevicesOther
}

/**
 * Apple-style grouped inset card with subtle hairline border and optional ambient tint.
 */
@Composable
fun AppleGroupedCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    borderColor: Color = LocalTelemetryColors.current.glassHighlight,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        border = BorderStroke(0.75.dp, borderColor),
    ) {
        Column(content = content)
    }
}

@Composable
fun AppleSectionTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun AppleIconBadge(
    icon: ImageVector,
    tint: Color,
    containerColor: Color = tint.copy(alpha = 0.18f),
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    contentDescription: String? = null,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
fun AppleDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = 16.dp),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
fun RadialBatteryGauge(
    batteryLevel: Int?,
    batterySource: BatterySource,
    modifier: Modifier = Modifier,
    size: Dp = 132.dp,
) {
    val targetFraction = (batteryLevel?.coerceIn(0, 100) ?: 0) / 100f
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "battery_sweep",
    )
    val gaugeColor = batteryColorFor(batteryLevel)
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 10.dp.toPx()
            val inset = strokePx / 2f + 2.dp.toPx()
            val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)

            if (batteryLevel != null) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            gaugeColor.copy(alpha = 0.14f),
                            Color.Transparent,
                        ),
                    ),
                    radius = this.size.minDimension * 0.48f,
                )
            }

            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )

            if (batteryLevel != null && animatedFraction > 0f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            gaugeColor.copy(alpha = 0.75f),
                            gaugeColor,
                            gaugeColor.copy(alpha = 0.9f),
                        ),
                    ),
                    startAngle = -90f,
                    sweepAngle = 360f * animatedFraction,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = if ((batteryLevel ?: 100) <= 20) Icons.Default.BatteryAlert else Icons.Default.BatteryChargingFull,
                contentDescription = "Nivel de batería",
                tint = gaugeColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = batteryLevel?.let { "$it%" } ?: "--%",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = when {
                    batteryLevel == null -> "Sin lectura"
                    batterySource == BatterySource.GATT_BAS -> "En vivo"
                    else -> "Sistema"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun BatterySparklineCard(
    samples: List<BatteryTelemetryEntity>,
    analytics: com.example.data.analytics.BatteryAnalyticsSummary,
    modifier: Modifier = Modifier,
) {
    val latest = samples.lastOrNull()?.batteryLevel
    val lineColor = batteryColorFor(latest)

    AppleGroupedCard(modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Batería reciente",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = analytics.formatRemainingTime(),
                        style = MaterialTheme.typography.bodySmall,
                        color = lineColor,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = analytics.drainRatePerHour?.let { "${"%.1f".format(it)}%/h" } ?: "${samples.size} datos",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (samples.size < 2) {
                Text(
                    text = "Se mostrará la gráfica en cuanto cambie el porcentaje.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    val stepX = w / (samples.size - 1).coerceAtLeast(1)
                    val path = Path()
                    val fillPath = Path()

                    samples.forEachIndexed { idx, sample ->
                        val x = idx * stepX
                        val y = h - (sample.batteryLevel.coerceIn(0, 100) / 100f) * (h - 8.dp.toPx()) - 4.dp.toPx()
                        if (idx == 0) {
                            path.moveTo(x, y)
                            fillPath.moveTo(x, h)
                            fillPath.lineTo(x, y)
                        } else {
                            path.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                        if (idx == samples.lastIndex) {
                            fillPath.lineTo(x, h)
                            fillPath.close()
                        }
                    }

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(lineColor.copy(alpha = 0.25f), Color.Transparent),
                        ),
                    )
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }
        }
    }
}

@Composable
fun RssiSignalChip(rssi: Int?, modifier: Modifier = Modifier) {
    val telemetry = LocalTelemetryColors.current
    val label = when {
        rssi == null -> "Conectado"
        rssi >= -60 -> "Óptima"
        rssi >= -76 -> "Buena"
        else -> "Débil"
    }
    val color = when {
        rssi == null -> telemetry.signalCyan
        rssi >= -60 -> telemetry.batteryOptimal
        rssi >= -76 -> telemetry.batteryMedium
        else -> telemetry.batteryCritical
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Canvas(modifier = Modifier.size(7.dp)) {
                drawCircle(color = color)
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
            )
        }
    }
}

@Composable
fun PointerPreviewGlyph(
    preset: PointerPresetEntity,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    val accentColor = Color(preset.colorArgb)
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f

        if (preset.haloIntensity > 0.05f) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = preset.haloIntensity.coerceIn(0f, 1f) * 0.45f),
                        Color.Transparent,
                    ),
                ),
                radius = w * 0.48f,
                center = Offset(cx, cy),
            )
        }

        when (preset.shape) {
            PointerShape.TACTICAL_ARROW -> {
                val path = Path().apply {
                    moveTo(w * 0.22f, h * 0.16f)
                    lineTo(w * 0.78f, h * 0.50f)
                    lineTo(w * 0.49f, h * 0.57f)
                    lineTo(w * 0.38f, h * 0.84f)
                    close()
                }
                drawPath(path, color = accentColor)
                drawPath(path, color = Color(0xFF0A0F14), style = Stroke(width = 1.5.dp.toPx()))
            }

            PointerShape.PRECISION_RETICLE -> {
                val r = w * 0.27f
                drawCircle(color = accentColor, radius = r, style = Stroke(width = 2.dp.toPx()))
                val gap = w * 0.12f
                val out = w * 0.40f
                drawLine(accentColor, Offset(cx - out, cy), Offset(cx - gap, cy), strokeWidth = 2.dp.toPx())
                drawLine(accentColor, Offset(cx + gap, cy), Offset(cx + out, cy), strokeWidth = 2.dp.toPx())
                drawLine(accentColor, Offset(cx, cy - out), Offset(cx, cy - gap), strokeWidth = 2.dp.toPx())
                drawLine(accentColor, Offset(cx, cy + gap), Offset(cx, cy + out), strokeWidth = 2.dp.toPx())
                drawCircle(color = accentColor, radius = 2.5.dp.toPx())
            }

            PointerShape.MINIMAL_RING -> {
                drawCircle(color = accentColor, radius = w * 0.26f, style = Stroke(width = 2.5.dp.toPx()))
                drawCircle(color = accentColor, radius = 2.5.dp.toPx())
            }

            PointerShape.LASER_PRESENTER -> {
                drawCircle(color = accentColor, radius = w * 0.22f)
                drawCircle(color = Color.White, radius = w * 0.10f)
            }

            PointerShape.HIGH_CONTRAST_HAND -> {
                val path = Path().apply {
                    moveTo(w * 0.30f, h * 0.14f)
                    lineTo(w * 0.30f, h * 0.58f)
                    lineTo(w * 0.18f, h * 0.50f)
                    lineTo(w * 0.34f, h * 0.84f)
                    lineTo(w * 0.68f, h * 0.84f)
                    lineTo(w * 0.72f, h * 0.48f)
                    lineTo(w * 0.44f, h * 0.42f)
                    lineTo(w * 0.44f, h * 0.14f)
                    close()
                }
                drawPath(path, color = accentColor)
                drawPath(path, color = Color(0xFF0A0F14), style = Stroke(width = 1.5.dp.toPx()))
            }
        }
    }
}

@Composable
fun AccessibilityDisclosureDialog(
    onAcceptAndOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        icon = {
            AppleIconBadge(
                icon = Icons.Default.Security,
                tint = MaterialTheme.colorScheme.primary,
                contentDescription = "Privacidad de Accesibilidad",
            )
        },
        title = {
            Text(
                text = "Permiso de Ayuda Visual",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Necesario únicamente para mostrar la píldora flotante, el foco visual y cambiar de perfil al abrir otras aplicaciones:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "• Detecta qué app abres para cambiar tu perfil y botones.\n• Muestra la píldora flotante y foco oscuro sobre la pantalla.\n• Ejecuta atajos del ratón (Atrás, Inicio, Pausa).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Sin registro de texto ni envíos fuera de tu teléfono.",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onAcceptAndOpenSettings,
                shape = CircleShape,
                modifier = Modifier.testTag("accept_accessibility_disclosure_button"),
            ) {
                Text("Ir a Ajustes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Ahora no")
            }
        },
    )
}

@Composable
fun FindMyPeripheralDialog(
    peripheral: LivePeripheralState,
    onPingSignal: () -> Unit,
    onDismiss: () -> Unit,
) {
    val telemetry = LocalTelemetryColors.current
    LaunchedEffect(peripheral.address) {
        while (true) {
            onPingSignal()
            delay(1_800L)
        }
    }

    val rssi = peripheral.rssi
    val proximityFraction = when {
        rssi == null -> 0.15f
        else -> ((rssi + 100) / 62f).coerceIn(0.08f, 1f)
    }
    val (proximityTitle, proximityColor) = when {
        rssi == null -> "Buscando señal…" to MaterialTheme.colorScheme.onSurfaceVariant
        rssi >= -55 -> "¡Muy cerca! (< 1 m)" to telemetry.batteryOptimal
        rssi >= -72 -> "Cerca de ti" to telemetry.signalCyan
        else -> "Lejos" to telemetry.batteryMedium
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        icon = {
            AppleIconBadge(
                icon = Icons.Default.Radar,
                tint = proximityColor,
                contentDescription = "Radar de proximidad",
            )
        },
        title = {
            Text(
                text = "Buscar ${peripheral.displayName}",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = proximityTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = proximityColor,
                )
                LinearProgressIndicator(
                    progress = { proximityFraction },
                    color = proximityColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape),
                )
                Text(
                    text = if (rssi != null) {
                        "Camina por la habitación: la barra se llena conforme te acercas al periférico."
                    } else {
                        "Algunos ratones Bluetooth clásicos no reportan distancia en vivo. Muévelo cerca o usa «Buscar cerca» para rastrearlo por BLE."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onPingSignal,
                shape = CircleShape,
            ) {
                Text("Actualizar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        },
    )
}
