package com.example

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.bluetooth.BluetoothPeripheralEngine
import com.example.pointer.PointerBitmapFactory
import com.example.service.PeripheralAccessibilityService
import com.example.service.PeripheralMonitorService
import com.example.ui.components.AccessibilityDisclosureDialog
import com.example.ui.screens.AutomationScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.PointerStudioScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.NexusHidTheme
import com.example.ui.viewmodel.NexusViewModel
import com.example.ui.viewmodel.PendingAccessibilityRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class NexusDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    DASHBOARD("dashboard", "Inicio", Icons.Filled.BluetoothConnected, Icons.Outlined.BluetoothConnected),
    POINTERS("pointers", "Puntero", Icons.Filled.Mouse, Icons.Outlined.Mouse),
    AUTOMATION("automation", "Atajos", Icons.Filled.Tune, Icons.Outlined.Tune),
    SETTINGS("settings", "Ajustes", Icons.Filled.Settings, Icons.Outlined.Settings),
}

class MainActivity : ComponentActivity() {

    private lateinit var viewModelRef: NexusViewModel

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (::viewModelRef.isInitialized) {
            viewModelRef.refreshBluetoothState(isAccessibilityServiceEnabled(this))
            if (viewModelRef.pendingStartAfterBtPermission) {
                viewModelRef.pendingStartAfterBtPermission = false
                if (hasConnectPermissionForFgs()) {
                    proceedToNotificationCheckAndStartService()
                } else {
                    viewModelRef.setBackgroundTelemetryEnabled(false)
                }
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (::viewModelRef.isInitialized && viewModelRef.pendingStartMonitorService) {
            viewModelRef.pendingStartMonitorService = false
            if (granted || hasNotificationPermission()) {
                viewModelRef.setBackgroundTelemetryEnabled(true)
                startMonitorServiceSafe()
            } else {
                viewModelRef.setBackgroundTelemetryEnabled(false)
            }
        }
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (::viewModelRef.isInitialized) {
            viewModelRef.refreshBluetoothState(isAccessibilityServiceEnabled(this))
        }
    }

    private val companionPairingLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && ::viewModelRef.isInitialized) {
            viewModelRef.onCompanionPairingResult(result.data)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appContainer = (application as NexusHidApp).container
        setContent {
            val vm: NexusViewModel = viewModel(factory = NexusViewModel.Factory(appContainer))
            viewModelRef = vm
            val uiState by vm.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(uiState.preferences.darkThemeEnabled) {
                val style = if (uiState.preferences.darkThemeEnabled) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            var notifPermissionGranted by remember { mutableStateOf(hasNotificationPermission()) }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        notifPermissionGranted = hasNotificationPermission()
                        val a11yEnabled = isAccessibilityServiceEnabled(this@MainActivity)
                        vm.refreshBluetoothState(a11yEnabled)
                        vm.resolvePendingAccessibilityRequest(a11yEnabled)
                        if (vm.pendingStartMonitorService && notifPermissionGranted && hasConnectPermissionForFgs()) {
                            vm.pendingStartMonitorService = false
                            vm.setBackgroundTelemetryEnabled(true)
                            startMonitorServiceSafe()
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(
                uiState.preferences.backgroundTelemetryEnabled,
                uiState.capabilities.hasConnectPermission,
                notifPermissionGranted,
            ) {
                if (uiState.preferences.backgroundTelemetryEnabled &&
                    hasConnectPermissionForFgs() &&
                    notifPermissionGranted
                ) {
                    startMonitorServiceSafe()
                }
            }

            NexusHidTheme(darkTheme = uiState.preferences.darkThemeEnabled) {
                NexusHidRoot(
                    uiState = uiState,
                    viewModel = vm,
                    onRequestBluetoothPermissions = {
                        val perms = BluetoothPeripheralEngine.requiredRuntimePermissions().toTypedArray()
                        bluetoothPermissionLauncher.launch(perms)
                    },
                    onEnableBluetooth = {
                        @SuppressLint("MissingPermission")
                        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                        runCatching { enableBluetoothLauncher.launch(intent) }
                            .onFailure { openBluetoothSettings() }
                    },
                    onOpenBluetoothSettings = { openBluetoothSettings() },
                    onOpenLocationSettings = { openLocationSettings() },
                    onOpenAccessibilitySettings = { openAccessibilitySettings() },
                    onLaunchCompanion = { onError ->
                        vm.launchCompanionPairing(
                            onChooserReady = { sender ->
                                companionPairingLauncher.launch(IntentSenderRequest.Builder(sender).build())
                            },
                            onError = onError,
                        )
                    },
                    onToggleBackgroundTelemetry = { enable ->
                        if (!enable) {
                            vm.pendingStartMonitorService = false
                            vm.pendingStartAfterBtPermission = false
                            vm.setBackgroundTelemetryEnabled(false)
                            runCatching {
                                stopService(Intent(this, PeripheralMonitorService::class.java))
                            }
                        } else if (!hasConnectPermissionForFgs()) {
                            vm.pendingStartAfterBtPermission = true
                            val perms = BluetoothPeripheralEngine.requiredRuntimePermissions().toTypedArray()
                            bluetoothPermissionLauncher.launch(perms)
                        } else {
                            proceedToNotificationCheckAndStartService()
                        }
                    },
                )
            }
        }
    }

    private fun hasConnectPermissionForFgs(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_CONNECT,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun proceedToNotificationCheckAndStartService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission()) {
            if (::viewModelRef.isInitialized) {
                viewModelRef.pendingStartMonitorService = true
            }
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            if (::viewModelRef.isInitialized) {
                viewModelRef.setBackgroundTelemetryEnabled(true)
            }
            startMonitorServiceSafe()
        }
    }

    private fun startMonitorServiceSafe() {
        if (!hasConnectPermissionForFgs()) return
        runCatching {
            ContextCompat.startForegroundService(
                this,
                Intent(this, PeripheralMonitorService::class.java),
            )
        }
    }

    private fun openBluetoothSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
    }

    private fun openLocationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return false
        val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        val expectedComponent = "${context.packageName}/${PeripheralAccessibilityService::class.java.name}"
        val shortComponent = "${context.packageName}/.service.PeripheralAccessibilityService"
        return enabledServices.any { info ->
            info.id == expectedComponent || info.id == shortComponent ||
                info.resolveInfo?.serviceInfo?.name == PeripheralAccessibilityService::class.java.name
        }
    }
}

@Composable
private fun NexusHidRoot(
    uiState: com.example.ui.viewmodel.NexusUiState,
    viewModel: NexusViewModel,
    onRequestBluetoothPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onLaunchCompanion: ((String) -> Unit) -> Unit,
    onToggleBackgroundTelemetry: (Boolean) -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: NexusDestination.DASHBOARD.route
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val rootView = LocalView.current

    var showAccessibilityDisclosure by remember { mutableStateOf(false) }

    // Apply custom PointerIcon globally across the entire app window
    LaunchedEffect(uiState.activeProfileContext.activePreset) {
        rootView.pointerIcon = PointerBitmapFactory.createPointerIcon(uiState.activeProfileContext.activePreset)
    }

    LaunchedEffect(viewModel) {
        viewModel.uiMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                runCatching {
                    val json = viewModel.exportProfilesJson()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("No se pudo abrir el archivo de destino")
                    }
                }.onSuccess {
                    snackbarHostState.showSnackbar("Configuración exportada correctamente")
                }.onFailure {
                    snackbarHostState.showSnackbar("Error al exportar respaldo")
                }
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: error("Archivo vacío")
                    }
                    viewModel.importProfilesJson(raw)
                }.onSuccess { result ->
                    snackbarHostState.showSnackbar(
                        "Importados: ${result.presetsImported} punteros, ${result.mappingsImported} mapeos, ${result.rulesImported} reglas"
                    )
                }.onFailure {
                    snackbarHostState.showSnackbar("Archivo JSON no válido")
                }
            }
        }
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val requestAccessibilityFor: (PendingAccessibilityRequest?) -> Unit = { request ->
        viewModel.stageAccessibilityRequest(request)
        showAccessibilityDisclosure = true
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    Column {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp,
                        ) {
                            NexusDestination.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(dest.route) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label,
                                        )
                                    },
                                    label = { Text(dest.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("nav_${dest.route}"),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        NexusDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label,
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.route}"),
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = NexusDestination.DASHBOARD.route,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize(),
                ) {
                    composable(NexusDestination.DASHBOARD.route) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            DashboardScreen(
                                uiState = uiState,
                                onRequestPermissions = onRequestBluetoothPermissions,
                                onEnableBluetooth = onEnableBluetooth,
                                onOpenSystemBluetoothSettings = onOpenBluetoothSettings,
                                onOpenLocationSettings = onOpenLocationSettings,
                                onStartScan = viewModel::startBleScan,
                                onStopScan = viewModel::stopBleScan,
                                onLaunchCompanionPairing = {
                                    onLaunchCompanion { err ->
                                        coroutineScope.launch { snackbarHostState.showSnackbar(err) }
                                    }
                                },
                                onConnectPeripheral = viewModel::connectPeripheral,
                                onDisconnectPeripheral = viewModel::disconnectPeripheral,
                                onRefreshBattery = viewModel::refreshBattery,
                                onPingFindSignal = viewModel::pingPeripheralSignal,
                                onSetPrimary = viewModel::setPrimaryPeripheral,
                                onRenamePeripheral = viewModel::renamePeripheral,
                                onForgetPeripheral = viewModel::forgetSavedPeripheral,
                                onToggleLaserMode = { enable ->
                                    if (enable && !uiState.isAccessibilityServiceEnabled) {
                                        requestAccessibilityFor(PendingAccessibilityRequest.EnableLaserMode)
                                    } else {
                                        viewModel.setActiveLaserMode(enable)
                                    }
                                },
                                onApplySmartMode = { mode ->
                                    val msg = "Modo '${mode.title}' activado"
                                    if ((mode.enableLaser || mode.enableSpotlight) && !uiState.isAccessibilityServiceEnabled) {
                                        requestAccessibilityFor(PendingAccessibilityRequest.ApplySmartMode(mode, msg))
                                    } else {
                                        viewModel.applySmartMode(mode, uiState.isAccessibilityServiceEnabled)
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    }
                                },
                                onOpenPointerStudio = { navigateToTab(NexusDestination.POINTERS.route) },
                                onDismissBanner = viewModel::clearBanner,
                                modifier = Modifier.widthIn(max = 760.dp),
                            )
                        }
                    }

                    composable(NexusDestination.POINTERS.route) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            PointerStudioScreen(
                                uiState = uiState,
                                onSelectPreset = viewModel::selectPointerPreset,
                                onSaveCustomPreset = { preset ->
                                    viewModel.savePointerPreset(preset, activateImmediately = true)
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("Preset guardado y activado")
                                    }
                                },
                                onDeleteCustomPreset = viewModel::deleteCustomPointerPreset,
                                onToggleHybridOverlay = { wantEnable ->
                                    if (wantEnable && !uiState.isAccessibilityServiceEnabled) {
                                        requestAccessibilityFor(PendingAccessibilityRequest.ToggleHybridOverlay)
                                    } else {
                                        viewModel.setHybridOverlayEnabled(wantEnable)
                                    }
                                },
                                onToggleLaserMode = { wantLaser ->
                                    if (wantLaser && !uiState.isAccessibilityServiceEnabled) {
                                        requestAccessibilityFor(PendingAccessibilityRequest.EnableLaserMode)
                                    } else {
                                        viewModel.setActiveLaserMode(wantLaser)
                                    }
                                },
                                onToggleSpotlightMode = { wantSpotlight ->
                                    if (wantSpotlight && !uiState.isAccessibilityServiceEnabled) {
                                        requestAccessibilityFor(PendingAccessibilityRequest.EnableSpotlightMode)
                                    } else {
                                        viewModel.setActiveSpotlightMode(wantSpotlight)
                                    }
                                },
                                onRequestAccessibilitySetup = { requestAccessibilityFor(null) },
                                onDispatchSandboxTrigger = { trigger ->
                                    val executed = viewModel.dispatchInputTrigger(trigger)
                                    if (executed != null) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Acción: ${executed.labelEs}")
                                        }
                                    } else if (!uiState.isAccessibilityServiceEnabled &&
                                        viewModel.isAccessibilityRequiredForTrigger(null, trigger)
                                    ) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Activa Ayuda Visual para ejecutar acciones del sistema")
                                        }
                                    }
                                },
                                modifier = Modifier.widthIn(max = 760.dp),
                            )
                        }
                    }

                    composable(NexusDestination.AUTOMATION.route) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            AutomationScreen(
                                uiState = uiState,
                                onSaveMapping = viewModel::saveButtonMapping,
                                onToggleMapping = viewModel::toggleButtonMapping,
                                onDeleteMapping = viewModel::deleteButtonMapping,
                                onTestTrigger = { scopeKey, trigger ->
                                    val executed = viewModel.dispatchInputTriggerInScope(scopeKey, trigger)
                                    val needsA11y = executed == null &&
                                        !uiState.isAccessibilityServiceEnabled &&
                                        viewModel.isAccessibilityRequiredForTrigger(scopeKey, trigger)
                                    if (needsA11y) {
                                        requestAccessibilityFor(PendingAccessibilityRequest.DispatchTrigger(scopeKey, trigger))
                                    } else {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(
                                                executed?.let { "Ejecutado: ${it.labelEs}" }
                                                    ?: "Asigna o activa una acción primero"
                                            )
                                        }
                                    }
                                },
                                onApplySmartMode = { mode ->
                                    val msg = "Paquete '${mode.title}' aplicado"
                                    if ((mode.enableLaser || mode.enableSpotlight) && !uiState.isAccessibilityServiceEnabled) {
                                        requestAccessibilityFor(PendingAccessibilityRequest.ApplySmartMode(mode, msg))
                                    } else {
                                        viewModel.applySmartMode(mode, uiState.isAccessibilityServiceEnabled)
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    }
                                },
                                onSaveAppRule = viewModel::saveAppProfileRule,
                                onToggleAppRule = viewModel::toggleAppProfileRule,
                                onDeleteAppRule = viewModel::deleteAppProfileRule,
                                onRequestAccessibilitySetup = { requestAccessibilityFor(null) },
                                modifier = Modifier.widthIn(max = 760.dp),
                            )
                        }
                    }

                    composable(NexusDestination.SETTINGS.route) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            SettingsScreen(
                                uiState = uiState,
                                onToggleLowBatteryAlerts = viewModel::setLowBatteryAlertsEnabled,
                                onChangeLowBatteryThreshold = viewModel::setLowBatteryThreshold,
                                onToggleBackgroundTelemetry = onToggleBackgroundTelemetry,
                                onToggleDarkTheme = viewModel::setDarkThemeEnabled,
                                onRequestAccessibilitySetup = { requestAccessibilityFor(null) },
                                onOpenBluetoothSettings = onOpenBluetoothSettings,
                                onExportProfiles = {
                                    exportJsonLauncher.launch("nexushid_backup.json")
                                },
                                onImportProfiles = {
                                    importJsonLauncher.launch(arrayOf("application/json", "text/*"))
                                },
                                modifier = Modifier.widthIn(max = 760.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAccessibilityDisclosure) {
        AccessibilityDisclosureDialog(
            onAcceptAndOpenSettings = {
                viewModel.acceptAccessibilityDisclosure()
                viewModel.markVisitedAccessibilitySettings()
                showAccessibilityDisclosure = false
                onOpenAccessibilitySettings()
            },
            onDismiss = {
                viewModel.clearPendingAccessibilityRequest()
                showAccessibilityDisclosure = false
            },
        )
    }
}
