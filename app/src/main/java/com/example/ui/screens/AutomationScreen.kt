package com.example.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bluetooth.InstalledAppInfo
import com.example.data.model.AppProfileRuleEntity
import com.example.data.model.ButtonMappingEntity
import com.example.data.model.InputTrigger
import com.example.data.model.MappedAction
import com.example.data.model.PointerPresetEntity
import com.example.data.model.SmartMode
import com.example.ui.components.AppleGroupedCard
import com.example.ui.components.AppleIconBadge
import com.example.ui.components.AppleSectionTitle
import com.example.ui.components.PointerPreviewGlyph
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.NexusUiState

@Composable
fun AutomationScreen(
    uiState: NexusUiState,
    onSaveMapping: (String, InputTrigger, MappedAction, String?) -> Unit,
    onToggleMapping: (ButtonMappingEntity) -> Unit,
    onDeleteMapping: (Long) -> Unit,
    onTestTrigger: (String, InputTrigger) -> Unit,
    onApplySmartMode: (SmartMode) -> Unit,
    onSaveAppRule: (AppProfileRuleEntity) -> Unit,
    onToggleAppRule: (AppProfileRuleEntity) -> Unit,
    onDeleteAppRule: (Long) -> Unit,
    onRequestAccessibilitySetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val telemetry = LocalTelemetryColors.current
    var selectedSection by remember { mutableIntStateOf(0) }
    var activeMappingScope by remember { mutableStateOf("GLOBAL") }
    var showAddRuleDialog by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<AppProfileRuleEntity?>(null) }
    var pendingLaunchAppTrigger by remember { mutableStateOf<InputTrigger?>(null) }

    val availableScopes = remember(uiState.appProfileRules) {
        listOf("GLOBAL" to "Global") + uiState.appProfileRules.map { it.packageName to it.appDisplayName }
    }

    LaunchedEffect(availableScopes) {
        if (availableScopes.none { it.first == activeMappingScope }) {
            activeMappingScope = "GLOBAL"
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column {
                Text(
                    text = "Atajos y Apps",
                    style = MaterialTheme.typography.headlineLarge,
                )
                Text(
                    text = "Asigna acciones a botones o cambia el puntero según la app.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedSection == 0,
                    onClick = { selectedSection = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.onPrimary,
                        inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    icon = { Icon(Icons.Default.Gesture, contentDescription = null) },
                    modifier = Modifier.testTag("tab_button_mappings"),
                ) {
                    Text("Botones y Gestos")
                }
                SegmentedButton(
                    selected = selectedSection == 1,
                    onClick = { selectedSection = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.onPrimary,
                        inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    icon = { Icon(Icons.Default.Apps, contentDescription = null) },
                    modifier = Modifier.testTag("tab_app_profiles"),
                ) {
                    Text("Por App")
                }
            }
        }

        if (uiState.lastExecutedAction != null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = telemetry.batteryOptimal.copy(alpha = 0.14f),
                    border = BorderStroke(0.75.dp, telemetry.batteryOptimal.copy(alpha = 0.4f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = telemetry.batteryOptimal,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Última acción: ${uiState.lastExecutedAction}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (selectedSection == 0) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppleSectionTitle(title = "Paquetes en 1 toque")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SmartMode.entries.forEach { mode ->
                            FilterChip(
                                selected = uiState.activeSmartMode == mode,
                                onClick = { onApplySmartMode(mode) },
                                shape = CircleShape,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                label = { Text(mode.title) },
                                modifier = Modifier.testTag("automation_pack_${mode.name.lowercase()}"),
                            )
                        }
                    }
                }
            }

            if (availableScopes.size > 1) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        availableScopes.forEach { (key, label) ->
                            FilterChip(
                                selected = activeMappingScope == key,
                                onClick = { activeMappingScope = key },
                                shape = CircleShape,
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }

            items(InputTrigger.entries, key = { it.name }) { trigger ->
                val existing = uiState.buttonMappings.firstOrNull {
                    it.profileKey == activeMappingScope && it.trigger == trigger
                }
                val inheritedGlobal = remember(uiState.buttonMappings, activeMappingScope, trigger) {
                    if (activeMappingScope != "GLOBAL") {
                        uiState.buttonMappings.firstOrNull {
                            it.profileKey == "GLOBAL" && it.trigger == trigger && it.isEnabled
                        }
                    } else {
                        null
                    }
                }
                ButtonMappingRowCard(
                    trigger = trigger,
                    existing = existing,
                    inheritedGlobal = inheritedGlobal,
                    installedApps = uiState.installedApps,
                    onSelectAction = { action ->
                        if (action == MappedAction.LAUNCH_APP) {
                            pendingLaunchAppTrigger = trigger
                        } else {
                            onSaveMapping(activeMappingScope, trigger, action, null)
                        }
                    },
                    onToggle = { if (existing != null) onToggleMapping(existing) },
                    onDelete = { if (existing != null) onDeleteMapping(existing.id) },
                    onTest = { onTestTrigger(activeMappingScope, trigger) },
                )
            }
        } else {
            item {
                AppleGroupedCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Cambio automático",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = if (uiState.isAccessibilityServiceEnabled) {
                                        uiState.activeProfileContext.lastExternalPackage?.let { pkg ->
                                            val friendly = uiState.installedApps.firstOrNull { it.packageName == pkg }?.appName ?: pkg
                                            "Última app detectada: $friendly"
                                        } ?: "Listo para detectar tus apps"
                                    } else {
                                        "Activa la Ayuda Visual para detectar apps"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!uiState.isAccessibilityServiceEnabled) {
                                OutlinedButton(
                                    onClick = onRequestAccessibilitySetup,
                                    shape = CircleShape,
                                    modifier = Modifier.testTag("automation_enable_a11y_button"),
                                ) {
                                    Text("Activar")
                                }
                            }
                        }

                        Button(
                            onClick = { showAddRuleDialog = true },
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("add_app_rule_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Elegir Aplicación y Puntero")
                        }
                    }
                }
            }

            val existingPackages = uiState.appProfileRules.map { it.packageName }.toSet()
            val popularKeywords = listOf(
                "youtube", "chrome", "spotify", "netflix", "disney", "prime",
                "docs", "slides", "drive", "gmail", "whatsapp", "telegram", "vlc",
            )
            val quickSuggestions = uiState.installedApps.filter { app ->
                app.packageName !in existingPackages && popularKeywords.any { kw ->
                    app.packageName.contains(kw, ignoreCase = true) ||
                        app.appName.contains(kw, ignoreCase = true)
                }
            }.take(6)

            if (quickSuggestions.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppleSectionTitle(title = "Sugerencias rápidas")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            quickSuggestions.forEach { app ->
                                val isPresentationApp = app.packageName.contains("slides", true) ||
                                    app.packageName.contains("docs", true) ||
                                    app.packageName.contains("office", true)
                                val isMediaApp = app.packageName.contains("youtube", true) ||
                                    app.packageName.contains("netflix", true) ||
                                    app.packageName.contains("spotify", true) ||
                                    app.packageName.contains("vlc", true)
                                FilterChip(
                                    selected = false,
                                    shape = CircleShape,
                                    onClick = {
                                        onSaveAppRule(
                                            AppProfileRuleEntity(
                                                packageName = app.packageName,
                                                appDisplayName = app.appName,
                                                pointerPresetId = when {
                                                    isPresentationApp -> 4L
                                                    isMediaApp -> 5L
                                                    else -> 1L
                                                },
                                                sensitivityMultiplier = if (isMediaApp) 1.2f else 1.0f,
                                                reverseScroll = false,
                                                laserModeEnabled = isPresentationApp,
                                                isEnabled = true,
                                            )
                                        )
                                    },
                                    label = { Text("+ ${app.appName}") },
                                    modifier = Modifier.testTag("quick_app_suggestion_${app.packageName}"),
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.appProfileRules.isEmpty()) {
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
                                icon = Icons.Default.Tune,
                                tint = MaterialTheme.colorScheme.primary,
                                size = 46.dp,
                                iconSize = 22.dp,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Sin reglas por aplicación",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Asocia una app con un puntero o sensibilidad distinta.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(uiState.appProfileRules, key = { it.id }) { rule ->
                    val linkedPreset = uiState.pointerPresets.firstOrNull { it.id == rule.pointerPresetId }
                    AppProfileRuleCard(
                        rule = rule,
                        preset = linkedPreset,
                        onClick = { editingRule = rule },
                        onToggle = { onToggleAppRule(rule) },
                        onDelete = { onDeleteAppRule(rule.id) },
                    )
                }
            }
        }
    }

    if (showAddRuleDialog || editingRule != null) {
        AddAppProfileRuleDialog(
            installedApps = uiState.installedApps,
            presets = uiState.pointerPresets,
            existingRules = uiState.appProfileRules,
            editingRule = editingRule,
            onSave = { rule ->
                onSaveAppRule(rule)
                showAddRuleDialog = false
                editingRule = null
            },
            onDismiss = {
                showAddRuleDialog = false
                editingRule = null
            },
        )
    }

    pendingLaunchAppTrigger?.let { targetTrigger ->
        PickLaunchAppDialog(
            installedApps = uiState.installedApps,
            onPick = { app ->
                onSaveMapping(activeMappingScope, targetTrigger, MappedAction.LAUNCH_APP, app.packageName)
                pendingLaunchAppTrigger = null
            },
            onDismiss = { pendingLaunchAppTrigger = null },
        )
    }
}

@Composable
private fun ButtonMappingRowCard(
    trigger: InputTrigger,
    existing: ButtonMappingEntity?,
    inheritedGlobal: ButtonMappingEntity?,
    installedApps: List<InstalledAppInfo>,
    onSelectAction: (MappedAction) -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onTest: () -> Unit,
) {
    val telemetry = LocalTelemetryColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val effectiveForTarget = existing ?: inheritedGlobal
    val targetAppName = remember(effectiveForTarget?.targetAppPackage, installedApps) {
        effectiveForTarget?.targetAppPackage?.let { pkg ->
            installedApps.firstOrNull { it.packageName == pkg }?.appName ?: pkg
        }
    }
    val supportedActions = remember {
        MappedAction.entries.filter { action ->
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ||
                (action != MappedAction.LOCK_SCREEN && action != MappedAction.SCREENSHOT)
        }
    }
    val isGesture = trigger.name.startsWith("GESTURE_")

    AppleGroupedCard {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppleIconBadge(
                    icon = if (isGesture) Icons.Default.Gesture else Icons.Default.Mouse,
                    tint = if (existing != null || inheritedGlobal != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    size = 36.dp,
                    iconSize = 18.dp,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = trigger.labelEs,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val actionText = when {
                        existing == null && inheritedGlobal != null -> {
                            val base = if (inheritedGlobal.action == MappedAction.LAUNCH_APP && targetAppName != null) {
                                "Abrir $targetAppName"
                            } else {
                                inheritedGlobal.action.labelEs
                            }
                            "Global: $base"
                        }
                        existing == null -> "Sin acción"
                        !existing.isEnabled -> "Desactivado en esta app"
                        existing.action == MappedAction.LAUNCH_APP && targetAppName != null -> "Abrir $targetAppName"
                        else -> existing.action.labelEs
                    }
                    Text(
                        text = actionText,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            existing != null && !existing.isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
                            existing != null -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                if ((existing != null && existing.isEnabled) || (existing == null && inheritedGlobal != null)) {
                    IconButton(onClick = onTest) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Probar acción asignada",
                            tint = telemetry.batteryOptimal,
                        )
                    }
                }
                if (existing != null) {
                    Switch(
                        checked = existing.isEnabled,
                        onCheckedChange = { onToggle() },
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    Surface(
                        onClick = { menuExpanded = true },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("select_action_${trigger.name}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = existing?.action?.labelEs ?: "Elegir acción",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        supportedActions.forEach { action ->
                            DropdownMenuItem(
                                text = { Text(action.labelEs) },
                                onClick = {
                                    onSelectAction(action)
                                    menuExpanded = false
                                },
                            )
                        }
                    }
                }

                if (existing != null) {
                    TextButton(onClick = onDelete) {
                        Text("Quitar", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppProfileRuleCard(
    rule: AppProfileRuleEntity,
    preset: PointerPresetEntity?,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    AppleGroupedCard {
        Surface(
            onClick = onClick,
            color = androidx.compose.ui.graphics.Color.Transparent,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (preset != null) {
                    PointerPreviewGlyph(preset = preset, size = 38.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.appDisplayName,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${preset?.name ?: "Puntero"} • x${"%.1f".format(rule.sensitivityMultiplier)}${if (rule.laserModeEnabled) " • Láser" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = rule.isEnabled,
                    onCheckedChange = { onToggle() },
                )
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Eliminar regla por app",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddAppProfileRuleDialog(
    installedApps: List<InstalledAppInfo>,
    presets: List<PointerPresetEntity>,
    existingRules: List<AppProfileRuleEntity>,
    editingRule: AppProfileRuleEntity?,
    onSave: (AppProfileRuleEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var searchQuery by remember(editingRule) { mutableStateOf("") }
    var selectedApp by remember(editingRule) {
        mutableStateOf(
            if (editingRule != null) {
                InstalledAppInfo(editingRule.packageName, editingRule.appDisplayName)
            } else {
                installedApps.firstOrNull()
            }
        )
    }
    LaunchedEffect(installedApps, editingRule) {
        if (editingRule == null && selectedApp == null) {
            selectedApp = installedApps.firstOrNull()
        }
    }
    var selectedPresetId by remember(editingRule) {
        mutableStateOf(editingRule?.pointerPresetId ?: presets.firstOrNull()?.id ?: 1L)
    }
    var sensitivity by remember(editingRule) {
        mutableFloatStateOf(editingRule?.sensitivityMultiplier ?: 1.0f)
    }
    var reverseScroll by remember(editingRule) {
        mutableStateOf(editingRule?.reverseScroll ?: false)
    }
    var laserMode by remember(editingRule) {
        mutableStateOf(editingRule?.laserModeEnabled ?: false)
    }

    val filteredApps = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps.take(30)
        else installedApps.filter {
            it.appName.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }.take(30)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(if (editingRule != null) "Editar ${editingRule.appDisplayName}" else "Nueva regla por app") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (editingRule == null) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Buscar aplicación") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (filteredApps.isEmpty()) {
                        Text(
                            text = if (installedApps.isEmpty()) {
                                "No se detectaron aplicaciones iniciables en el teléfono."
                            } else {
                                "Sin coincidencias para «$searchQuery»."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 140.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(filteredApps, key = { it.packageName }) { app ->
                                val isChosen = selectedApp?.packageName == app.packageName
                                Surface(
                                    onClick = { selectedApp = app },
                                    shape = MaterialTheme.shapes.small,
                                    color = if (isChosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                        Text(app.appName, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            app.packageName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Text("Puntero:", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = selectedPresetId == preset.id,
                            onClick = { selectedPresetId = preset.id },
                            shape = CircleShape,
                            label = { Text(preset.name) },
                        )
                    }
                }

                Text(
                    text = "Velocidad en zona de prueba: ${"%.1f".format(sensitivity)}x",
                    style = MaterialTheme.typography.labelLarge,
                )
                Slider(
                    value = sensitivity,
                    onValueChange = { sensitivity = it },
                    valueRange = 0.5f..2.0f,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Activar puntero láser", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = laserMode, onCheckedChange = { laserMode = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Invertir scroll en gestos", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = reverseScroll, onCheckedChange = { reverseScroll = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedApp != null,
                shape = CircleShape,
                onClick = {
                    val app = selectedApp ?: return@Button
                    val existingId = editingRule?.id
                        ?: existingRules.firstOrNull { it.packageName == app.packageName }?.id
                        ?: 0L
                    onSave(
                        AppProfileRuleEntity(
                            id = existingId,
                            packageName = app.packageName,
                            appDisplayName = app.appName,
                            pointerPresetId = selectedPresetId,
                            sensitivityMultiplier = sensitivity,
                            reverseScroll = reverseScroll,
                            laserModeEnabled = laserMode,
                            isEnabled = editingRule?.isEnabled ?: true,
                        )
                    )
                },
            ) {
                Text(if (editingRule != null) "Guardar cambios" else "Crear regla")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
    )
}

@Composable
private fun PickLaunchAppDialog(
    installedApps: List<InstalledAppInfo>,
    onPick: (InstalledAppInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(installedApps, query) {
        if (query.isBlank()) installedApps.take(40)
        else installedApps.filter {
            it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }.take(40)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text("Elegir aplicación") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Buscar app instalada") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = if (installedApps.isEmpty()) {
                            "No se detectaron aplicaciones iniciables en el teléfono."
                        } else {
                            "Sin coincidencias para «$query»."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            Surface(
                                onClick = { onPick(app) },
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                    Text(app.appName, style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        app.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
    )
}
