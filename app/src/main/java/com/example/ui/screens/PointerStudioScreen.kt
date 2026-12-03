package com.example.ui.screens

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.InputTrigger
import com.example.data.model.PointerPresetEntity
import com.example.data.model.PointerShape
import com.example.pointer.PointerBitmapFactory
import com.example.ui.components.AppleDivider
import com.example.ui.components.AppleGroupedCard
import com.example.ui.components.AppleIconBadge
import com.example.ui.components.AppleSectionTitle
import com.example.ui.components.PointerPreviewGlyph
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.NexusUiState
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun PointerStudioScreen(
    uiState: NexusUiState,
    onSelectPreset: (Long) -> Unit,
    onSaveCustomPreset: (PointerPresetEntity) -> Unit,
    onDeleteCustomPreset: (Long) -> Unit,
    onToggleHybridOverlay: (Boolean) -> Unit,
    onToggleLaserMode: (Boolean) -> Unit,
    onToggleSpotlightMode: (Boolean) -> Unit,
    onRequestAccessibilitySetup: () -> Unit,
    onDispatchSandboxTrigger: (InputTrigger) -> Unit,
    modifier: Modifier = Modifier,
) {
    val telemetry = LocalTelemetryColors.current
    val activePreset = uiState.activeProfileContext.activePreset
    val matchedRule = uiState.activeProfileContext.matchedRule
    val sensitivityMultiplier = matchedRule?.sensitivityMultiplier ?: 1.0f
    val reverseScroll = matchedRule?.reverseScroll == true

    var draftShape by remember(activePreset) { mutableStateOf(activePreset.shape) }
    var draftColorArgb by remember(activePreset) { mutableStateOf(activePreset.colorArgb) }
    var draftScale by remember(activePreset) { mutableFloatStateOf(activePreset.scale) }
    var draftHalo by remember(activePreset) { mutableFloatStateOf(activePreset.haloIntensity) }
    var draftRipple by remember(activePreset) { mutableStateOf(activePreset.clickRippleEnabled) }
    var showSaveDialog by remember { mutableStateOf(false) }

    val draftPreset = remember(activePreset, draftShape, draftColorArgb, draftScale, draftHalo, draftRipple) {
        val (hotspotX, hotspotY) = if (draftShape == activePreset.shape) {
            activePreset.hotspotXRatio to activePreset.hotspotYRatio
        } else {
            canonicalHotspotFor(draftShape)
        }
        activePreset.copy(
            shape = draftShape,
            colorArgb = draftColorArgb,
            scale = draftScale,
            hotspotXRatio = hotspotX,
            hotspotYRatio = hotspotY,
            haloIntensity = draftHalo,
            clickRippleEnabled = draftRipple,
        )
    }

    var cursorPos by remember { mutableStateOf(Offset.Zero) }
    var currentHz by remember { mutableIntStateOf(0) }
    var peakHz by remember { mutableIntStateOf(0) }
    var velocityPxPerSec by remember { mutableIntStateOf(0) }
    var motionSampleSeq by remember { mutableIntStateOf(0) }
    var lastEventLabel by remember { mutableStateOf("Mueve el ratón o desliza aquí para probar el puntero") }
    var ripplePos by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(ripplePos) {
        if (ripplePos != null) {
            kotlinx.coroutines.delay(450L)
            ripplePos = null
        }
    }

    LaunchedEffect(motionSampleSeq) {
        if (motionSampleSeq > 0) {
            kotlinx.coroutines.delay(1_400L)
            currentHz = 0
            velocityPxPerSec = 0
        }
    }

    val paletteOptions = remember {
        listOf(
            0xFF0A84FFL to "Azul Apple",
            0xFF30D158L to "Verde Esmeralda",
            0xFFBF5AF2L to "Púrpura Láser",
            0xFFFF9F0AL to "Ámbar",
            0xFFFF453AL to "Rojo Coral",
            0xFFF5F5F7L to "Blanco Titanio",
        )
    }

    val hybridActive = (uiState.preferences.hybridOverlayEnabled || uiState.activeProfileContext.hybridOverlayEnabled) &&
        uiState.isAccessibilityServiceEnabled
    val laserActive = uiState.isAccessibilityServiceEnabled &&
        (uiState.activeProfileContext.laserModeActive || (hybridActive && uiState.preferences.activeLaserMode))
    val spotlightActive = hybridActive && uiState.preferences.activeSpotlightMode

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Column {
                Text(
                    text = "Puntero",
                    style = MaterialTheme.typography.headlineLarge,
                )
                Text(
                    text = "Personaliza su estilo, tamaño y ayudas visuales en pantalla.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            val fluencyLabel = when {
                currentHz == 0 -> "En espera"
                currentHz >= 120 -> "Ultra fluida"
                currentHz >= 60 -> "Muy fluida"
                else -> "Normal"
            }
            AppleGroupedCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppleIconBadge(
                                icon = Icons.Default.Mouse,
                                tint = MaterialTheme.colorScheme.primary,
                                size = 34.dp,
                                iconSize = 18.dp,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Zona de Prueba",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Fluidez: $fluencyLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                peakHz = 0
                                currentHz = 0
                                velocityPxPerSec = 0
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            val badgeText = when {
                                currentHz > 0 -> "$currentHz Hz (máx $peakHz) • $velocityPxPerSec px/s"
                                peakHz > 0 -> "Máx $peakHz Hz • X:${cursorPos.x.roundToInt()} Y:${cursorPos.y.roundToInt()}"
                                else -> "X:${cursorPos.x.roundToInt()} Y:${cursorPos.y.roundToInt()}"
                            }
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(172.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .border(0.75.dp, telemetry.glassHighlight, MaterialTheme.shapes.small)
                            .testTag("pointer_sandbox_area"),
                    ) {
                        PointerSandboxAndroidView(
                            preset = draftPreset,
                            sensitivityMultiplier = sensitivityMultiplier,
                            reverseScroll = reverseScroll,
                            isAccessibilityServiceEnabled = uiState.isAccessibilityServiceEnabled,
                            onHoverPosition = { pos -> cursorPos = pos },
                            onClickRipple = { pos -> ripplePos = pos },
                            onMotionSample = { hz, vel ->
                                currentHz = hz
                                if (hz > peakHz) peakHz = hz
                                velocityPxPerSec = vel
                                motionSampleSeq++
                            },
                            onEventDetected = { label, trigger ->
                                lastEventLabel = label
                                if (trigger != null) {
                                    onDispatchSandboxTrigger(trigger)
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )

                        val dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
                        val showSandboxLaser = laserActive
                        val showSandboxSpotlight = spotlightActive
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val step = 22.dp.toPx()
                            var x = step
                            while (x < size.width) {
                                var y = step
                                while (y < size.height) {
                                    drawCircle(
                                        color = dotColor,
                                        radius = 1.2.dp.toPx(),
                                        center = Offset(x, y),
                                    )
                                    y += step
                                }
                                x += step
                            }

                            val focusPoint = if (cursorPos != Offset.Zero) cursorPos else Offset(size.width / 2f, size.height / 2f)
                            if (showSandboxSpotlight) {
                                drawRect(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.55f),
                                        ),
                                        center = focusPoint,
                                        radius = size.minDimension * 0.48f,
                                    ),
                                )
                            }

                            if (showSandboxLaser && cursorPos != Offset.Zero) {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            Color(draftPreset.colorArgb).copy(alpha = 0.45f),
                                            Color.Transparent,
                                        ),
                                        center = focusPoint,
                                        radius = 28.dp.toPx(),
                                    ),
                                    radius = 28.dp.toPx(),
                                    center = focusPoint,
                                )
                            }

                            val ripple = ripplePos
                            if (ripple != null && draftPreset.clickRippleEnabled) {
                                drawCircle(
                                    color = Color(draftPreset.colorArgb).copy(alpha = 0.5f),
                                    radius = 26.dp.toPx(),
                                    center = ripple,
                                    style = Stroke(width = 2.5.dp.toPx()),
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.TouchApp,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = lastEventLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppleSectionTitle(
                    title = "Estilos listos (${uiState.pointerPresets.size})",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    uiState.pointerPresets.forEach { preset ->
                        val isSelected = preset.id == activePreset.id
                        Surface(
                            onClick = { onSelectPreset(preset.id) },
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
                                .width(136.dp)
                                .testTag("pointer_preset_${preset.id}"),
                        ) {
                            Box {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    PointerPreviewGlyph(
                                        preset = preset,
                                        size = 44.dp,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = preset.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${(preset.scale * 100).roundToInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (!preset.isBuiltIn) {
                                    IconButton(
                                        onClick = { onDeleteCustomPreset(preset.id) },
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "Eliminar estilo ${preset.name}",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppleSectionTitle(
                    title = "Ayudas Visuales",
                    subtitle = if (uiState.isAccessibilityServiceEnabled) {
                        "Píldora flotante, foco oscuro y cambio por app"
                    } else {
                        "Activa el permiso para usarlas fuera de la app"
                    },
                )
                AppleGroupedCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleIconBadge(
                            icon = Icons.Default.Layers,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Mostrar en otras apps", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Mantiene puntero flotante y controles visibles",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = hybridActive,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable && !uiState.isAccessibilityServiceEnabled) {
                                    onRequestAccessibilitySetup()
                                } else {
                                    onToggleHybridOverlay(wantEnable)
                                }
                            },
                            modifier = Modifier.testTag("hybrid_overlay_switch"),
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
                            icon = Icons.Default.FlashOn,
                            tint = telemetry.laserViolet,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Puntero láser", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Resalta lo que señalas al presentar",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = laserActive,
                            onCheckedChange = { wantLaser ->
                                if (wantLaser && !uiState.isAccessibilityServiceEnabled) {
                                    onRequestAccessibilitySetup()
                                } else {
                                    onToggleLaserMode(wantLaser)
                                }
                            },
                            modifier = Modifier.testTag("laser_mode_switch"),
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
                            icon = Icons.Default.CenterFocusStrong,
                            tint = telemetry.batteryOptimal,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Foco oscuro", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Oscurece los bordes (toca la píldora flotante para mover zona)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = spotlightActive,
                            onCheckedChange = { wantSpotlight ->
                                if (wantSpotlight && !uiState.isAccessibilityServiceEnabled) {
                                    onRequestAccessibilitySetup()
                                } else {
                                    onToggleSpotlightMode(wantSpotlight)
                                }
                            },
                            modifier = Modifier.testTag("spotlight_mode_switch"),
                        )
                    }

                    if (!uiState.isAccessibilityServiceEnabled) {
                        AppleDivider()
                        Box(modifier = Modifier.padding(14.dp)) {
                            OutlinedButton(
                                onClick = onRequestAccessibilitySetup,
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("enable_accessibility_cta"),
                            ) {
                                Text("Activar Ayuda Visual en Ajustes")
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppleSectionTitle(title = "Personalizar")
                AppleGroupedCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Forma y Color",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            PointerPreviewGlyph(preset = draftPreset, size = 34.dp)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PointerShape.entries.forEach { shape ->
                                FilterChip(
                                    selected = draftShape == shape,
                                    onClick = { draftShape = shape },
                                    shape = CircleShape,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    label = { Text(shape.labelEs) },
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            paletteOptions.forEach { (argb, colorName) ->
                                val selected = draftColorArgb == argb
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .semantics {
                                            contentDescription = "Color $colorName"
                                            role = Role.Button
                                        }
                                        .clickable { draftColorArgb = argb },
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(
                                                width = if (selected) 3.dp else 1.dp,
                                                color = if (selected) MaterialTheme.colorScheme.onSurface else telemetry.glassHighlight,
                                                shape = CircleShape,
                                            ),
                                    )
                                }
                            }
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Tamaño", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = "${(draftScale * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Slider(
                                value = draftScale,
                                onValueChange = { draftScale = it },
                                valueRange = 0.75f..2.10f,
                            )
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Brillo del contorno", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = "${(draftHalo * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Slider(
                                value = draftHalo,
                                onValueChange = { draftHalo = it },
                                valueRange = 0.0f..1.0f,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Onda visual al hacer clic",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Switch(
                                checked = draftRipple,
                                onCheckedChange = { draftRipple = it },
                            )
                        }

                        if (activePreset.isBuiltIn) {
                            Text(
                                text = "Estilo integrado de fábrica: pulsa «Guardar nuevo» para crear tu copia personalizada.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { onSaveCustomPreset(draftPreset) },
                                enabled = !activePreset.isBuiltIn,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Text("Actualizar")
                            }
                            Button(
                                onClick = { showSaveDialog = true },
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_new_pointer_preset_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Guardar nuevo")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        var newName by remember { mutableStateOf("Mi ${draftShape.labelEs}") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Guardar estilo de puntero") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Nombre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    onClick = {
                        onSaveCustomPreset(
                            draftPreset.copy(
                                id = 0L,
                                name = newName.trim().ifBlank { "Mi puntero" },
                                isBuiltIn = false,
                            )
                        )
                        showSaveDialog = false
                    },
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancelar")
                }
            },
        )
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun PointerSandboxAndroidView(
    preset: PointerPresetEntity,
    sensitivityMultiplier: Float,
    reverseScroll: Boolean,
    isAccessibilityServiceEnabled: Boolean,
    onHoverPosition: (Offset) -> Unit,
    onClickRipple: (Offset) -> Unit,
    onMotionSample: (Int, Int) -> Unit,
    onEventDetected: (String, InputTrigger?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestSensitivity by rememberUpdatedState(sensitivityMultiplier)
    val latestReverseScroll by rememberUpdatedState(reverseScroll)
    val latestA11yEnabled by rememberUpdatedState(isAccessibilityServiceEnabled)

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val swipeThresholdPx = 28f * ctx.resources.displayMetrics.density
            var dragStart: Offset? = null
            var lastEventTimeMs = 0L
            var lastActionFeedbackAtMs = 0L
            var lastPos = Offset.Zero
            val handler = Handler(Looper.getMainLooper())
            var rightButtonDown = false
            var nonPrimaryButtonHeldInGesture = false
            var secondaryLongPressFired = false
            var suppressNextActionUpLabel = false
            fun reportActionFeedback(label: String, trigger: InputTrigger? = null) {
                lastActionFeedbackAtMs = SystemClock.elapsedRealtime()
                onEventDetected(label, trigger)
            }
            val secondaryLongPressRunnable = Runnable {
                secondaryLongPressFired = true
                reportActionFeedback(
                    "Botón: ${InputTrigger.LONG_PRESS_SECONDARY.labelEs}",
                    InputTrigger.LONG_PRESS_SECONDARY,
                )
            }

            View(ctx).apply {
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                tag = preset
                pointerIcon = PointerBitmapFactory.createPointerIcon(preset)

                addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) = Unit
                    override fun onViewDetachedFromWindow(v: View) {
                        handler.removeCallbacks(secondaryLongPressRunnable)
                    }
                })

                fun recordMotion(x: Float, y: Float, eventTime: Long) {
                    if (lastEventTimeMs > 0L) {
                        val dtMs = (eventTime - lastEventTimeMs).coerceAtLeast(1L)
                        if (dtMs <= 250L) {
                            val hz = (1000f / dtMs).roundToInt().coerceIn(1, 2000)
                            val dist = hypot(x - lastPos.x, y - lastPos.y)
                            val vel = ((dist / dtMs) * 1000f * latestSensitivity).roundToInt()
                            onMotionSample(hz, vel)
                        }
                    }
                    lastEventTimeMs = eventTime
                    lastPos = Offset(x, y)
                }

                setOnHoverListener { _, event ->
                    onHoverPosition(Offset(event.x, event.y))
                    if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
                        recordMotion(event.x, event.y, event.eventTime)
                        if (SystemClock.elapsedRealtime() - lastActionFeedbackAtMs > 1_200L) {
                            onEventDetected("Puntero activo", null)
                        }
                    }
                    false
                }

                setOnKeyListener { _, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        val trigger = when (keyCode) {
                            KeyEvent.KEYCODE_FORWARD, KeyEvent.KEYCODE_BUTTON_5 -> InputTrigger.SIDE_FORWARD
                            KeyEvent.KEYCODE_BUTTON_4 -> InputTrigger.SIDE_BACK
                            KeyEvent.KEYCODE_BACK -> if (event.isFromSource(InputDevice.SOURCE_MOUSE)) InputTrigger.SIDE_BACK else null
                            KeyEvent.KEYCODE_BUTTON_3 -> InputTrigger.MIDDLE_CLICK
                            else -> null
                        }
                        if (trigger != null) {
                            reportActionFeedback(
                                "Botón: ${trigger.labelEs}",
                                if (latestA11yEnabled) null else trigger,
                            )
                            return@setOnKeyListener true
                        }
                    }
                    false
                }

                setOnGenericMotionListener { _, event ->
                    when {
                        event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS -> {
                            onClickRipple(Offset(event.x, event.y))
                            if (event.actionButton == MotionEvent.BUTTON_SECONDARY) {
                                rightButtonDown = true
                                nonPrimaryButtonHeldInGesture = true
                                secondaryLongPressFired = false
                                suppressNextActionUpLabel = true
                                handler.removeCallbacks(secondaryLongPressRunnable)
                                handler.postDelayed(secondaryLongPressRunnable, 550L)
                                reportActionFeedback("Clic derecho detectado", null)
                                return@setOnGenericMotionListener true
                            }
                            val trigger = when (event.actionButton) {
                                MotionEvent.BUTTON_TERTIARY -> InputTrigger.MIDDLE_CLICK
                                MotionEvent.BUTTON_BACK -> InputTrigger.SIDE_BACK
                                MotionEvent.BUTTON_FORWARD -> InputTrigger.SIDE_FORWARD
                                else -> null
                            }
                            if (trigger != null) {
                                nonPrimaryButtonHeldInGesture = true
                                suppressNextActionUpLabel = true
                                reportActionFeedback("Botón: ${trigger.labelEs}", trigger)
                                return@setOnGenericMotionListener true
                            }
                            true
                        }
                        event.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE -> {
                            if (event.actionButton == MotionEvent.BUTTON_SECONDARY) {
                                suppressNextActionUpLabel = true
                                handler.removeCallbacks(secondaryLongPressRunnable)
                                if (rightButtonDown && !secondaryLongPressFired) {
                                    reportActionFeedback("Clic derecho soltado", null)
                                }
                                rightButtonDown = false
                                secondaryLongPressFired = false
                            }
                            true
                        }
                        event.actionMasked == MotionEvent.ACTION_SCROLL -> {
                            val rawV = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                            val effectiveV = if (latestReverseScroll) -rawV else rawV
                            val dir = if (effectiveV >= 0f) "↑" else "↓"
                            val suffix = if (latestReverseScroll) " (invertida)" else ""
                            reportActionFeedback("Rueda $dir$suffix", null)
                            true
                        }
                        else -> false
                    }
                }

                setOnTouchListener { view, event ->
                    val nonPrimaryMask = MotionEvent.BUTTON_SECONDARY or
                        MotionEvent.BUTTON_TERTIARY or
                        MotionEvent.BUTTON_BACK or
                        MotionEvent.BUTTON_FORWARD
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            view.parent?.requestDisallowInterceptTouchEvent(true)
                            requestFocus()
                            val hasNonPrimaryButton = (event.buttonState and nonPrimaryMask) != 0 || rightButtonDown
                            nonPrimaryButtonHeldInGesture = hasNonPrimaryButton
                            suppressNextActionUpLabel = hasNonPrimaryButton
                            dragStart = Offset(event.x, event.y)
                            lastEventTimeMs = event.eventTime
                            lastPos = Offset(event.x, event.y)
                            onHoverPosition(Offset(event.x, event.y))
                            onClickRipple(Offset(event.x, event.y))
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if ((event.buttonState and nonPrimaryMask) != 0 || rightButtonDown) {
                                nonPrimaryButtonHeldInGesture = true
                            }
                            recordMotion(event.x, event.y, event.eventTime)
                            onHoverPosition(Offset(event.x, event.y))
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                            handler.removeCallbacks(secondaryLongPressRunnable)
                            val wasSecondaryLongPress = secondaryLongPressFired
                            if (!rightButtonDown) {
                                secondaryLongPressFired = false
                            }
                            val suppressUpLabel = suppressNextActionUpLabel
                            val blockSwipeForSecondary = rightButtonDown || nonPrimaryButtonHeldInGesture
                            suppressNextActionUpLabel = false
                            nonPrimaryButtonHeldInGesture = false
                            val start = dragStart
                            dragStart = null
                            if (start != null && !blockSwipeForSecondary) {
                                val dx = event.x - start.x
                                val dy = event.y - start.y
                                val trigger = when {
                                    abs(dx) > abs(dy) && abs(dx) > swipeThresholdPx -> {
                                        if (dx > 0) InputTrigger.GESTURE_SWIPE_RIGHT else InputTrigger.GESTURE_SWIPE_LEFT
                                    }
                                    abs(dy) > abs(dx) && abs(dy) > swipeThresholdPx -> {
                                        if (dy > 0) InputTrigger.GESTURE_SWIPE_DOWN else InputTrigger.GESTURE_SWIPE_UP
                                    }
                                    else -> null
                                }
                                if (trigger != null) {
                                    reportActionFeedback("Gesto: ${trigger.labelEs}", trigger)
                                } else if (!wasSecondaryLongPress && !suppressUpLabel) {
                                    reportActionFeedback("Clic detectado", null)
                                }
                            }
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                            handler.removeCallbacks(secondaryLongPressRunnable)
                            rightButtonDown = false
                            nonPrimaryButtonHeldInGesture = false
                            secondaryLongPressFired = false
                            suppressNextActionUpLabel = false
                            dragStart = null
                            true
                        }
                        else -> false
                    }
                }
            }
        },
        update = { view ->
            if (view.tag != preset) {
                view.tag = preset
                view.pointerIcon = PointerBitmapFactory.createPointerIcon(preset)
            }
        },
    )
}

private fun canonicalHotspotFor(shape: PointerShape): Pair<Float, Float> = when (shape) {
    PointerShape.TACTICAL_ARROW -> 0.14f to 0.14f
    PointerShape.PRECISION_RETICLE -> 0.50f to 0.50f
    PointerShape.MINIMAL_RING -> 0.50f to 0.50f
    PointerShape.LASER_PRESENTER -> 0.50f to 0.50f
    PointerShape.HIGH_CONTRAST_HAND -> 0.25f to 0.12f
}
