package com.example.pointer

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import com.example.data.model.AppProfileRuleEntity
import com.example.data.model.ButtonMappingEntity
import com.example.data.model.InputTrigger
import com.example.data.model.MappedAction
import com.example.data.model.PointerPresetEntity
import com.example.data.repository.PeripheralRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class ActiveProfileContext(
    val foregroundPackage: String? = null,
    val lastExternalPackage: String? = null,
    val matchedRule: AppProfileRuleEntity? = null,
    val activePreset: PointerPresetEntity = PeripheralRepository.defaultPointerPresets().first(),
    val effectiveMappings: Map<InputTrigger, MappedAction> = emptyMap(),
    val effectiveTargetApps: Map<InputTrigger, String?> = emptyMap(),
    val laserModeActive: Boolean = false,
    val spotlightModeActive: Boolean = false,
    val hybridOverlayEnabled: Boolean = false,
)

class ProfileOrchestrator(
    private val context: Context,
    private val repository: PeripheralRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _isAccessibilityServiceConnected = MutableStateFlow(false)
    val isAccessibilityServiceConnected: StateFlow<Boolean> =
        _isAccessibilityServiceConnected.asStateFlow()

    private val _foregroundPackage = MutableStateFlow<String?>(null)
    val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()

    private val _lastExternalPackage = MutableStateFlow<String?>(null)
    private val lastTriggerDispatchMs = ConcurrentHashMap<InputTrigger, Long>()

    private val _laserSuppressedPackages = MutableStateFlow<Set<String>>(emptySet())
    private val _latestMappings = MutableStateFlow<List<ButtonMappingEntity>>(emptyList())

    private val _lastExecutedAction = MutableStateFlow<String?>(null)
    val lastExecutedAction: StateFlow<String?> = _lastExecutedAction.asStateFlow()

    private val _accessibilityActionRequests = MutableSharedFlow<MappedAction>(extraBufferCapacity = 16)
    val accessibilityActionRequests: SharedFlow<MappedAction> =
        _accessibilityActionRequests.asSharedFlow()

    private val ruleInputsFlow = combine(
        repository.pointerPresets,
        repository.buttonMappings,
        repository.appProfileRules,
        repository.userPreferences,
    ) { presets, mappings, rules, prefs ->
        _latestMappings.value = mappings
        RuleInputs(presets, mappings, rules, prefs)
    }

    val activeContext: StateFlow<ActiveProfileContext> = combine(
        ruleInputsFlow,
        _foregroundPackage,
        _lastExternalPackage,
        _laserSuppressedPackages,
    ) { inputs, fgPkg, lastExtPkg, suppressedPkgs ->
        val matchedRule = fgPkg?.let { pkg ->
            inputs.rules.firstOrNull { it.isEnabled && it.packageName == pkg }
        }
        val targetPresetId = matchedRule?.pointerPresetId ?: inputs.prefs.activePointerPresetId
        val activePreset = inputs.presets.firstOrNull { it.id == targetPresetId }
            ?: inputs.presets.firstOrNull()
            ?: PeripheralRepository.defaultPointerPresets().first()

        val globalEnabled = inputs.mappings.filter { it.isEnabled && it.profileKey == "GLOBAL" }
        val appMappings = if (matchedRule != null) {
            inputs.mappings.filter { it.profileKey == matchedRule.packageName }
        } else {
            emptyList()
        }
        val disabledInApp = appMappings.filter { !it.isEnabled }.map { it.trigger }.toSet()
        val appEnabled = appMappings.filter { it.isEnabled }

        val effectiveActions = globalEnabled
            .filter { it.trigger !in disabledInApp }
            .associate { it.trigger to it.action } +
            appEnabled.associate { it.trigger to it.action }
        val effectiveTargets = globalEnabled
            .filter { it.trigger !in disabledInApp }
            .associate { it.trigger to it.targetAppPackage } +
            appEnabled.associate { it.trigger to it.targetAppPackage }

        val ruleLaserForced = matchedRule?.laserModeEnabled == true &&
            matchedRule.packageName !in suppressedPkgs
        val effectiveLaser = (inputs.prefs.hybridOverlayEnabled && inputs.prefs.activeLaserMode) ||
            ruleLaserForced
        val effectiveSpotlight = inputs.prefs.hybridOverlayEnabled && inputs.prefs.activeSpotlightMode

        ActiveProfileContext(
            foregroundPackage = fgPkg,
            lastExternalPackage = lastExtPkg,
            matchedRule = matchedRule,
            activePreset = activePreset,
            effectiveMappings = effectiveActions,
            effectiveTargetApps = effectiveTargets,
            laserModeActive = effectiveLaser,
            spotlightModeActive = effectiveSpotlight,
            hybridOverlayEnabled = inputs.prefs.hybridOverlayEnabled || ruleLaserForced,
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = ActiveProfileContext(),
    )

    fun isScrollInverted(): Boolean = activeContext.value.matchedRule?.reverseScroll == true

    fun setAccessibilityServiceConnected(connected: Boolean) {
        _isAccessibilityServiceConnected.value = connected
    }

    fun onForegroundPackageChanged(packageName: String?) {
        if (!packageName.isNullOrBlank()) {
            if (packageName != context.packageName) {
                _lastExternalPackage.value = packageName
            }
            if (packageName != _foregroundPackage.value) {
                _laserSuppressedPackages.value = emptySet()
                _foregroundPackage.value = packageName
            }
        }
    }

    fun setLaserEnabledFromUi(enabled: Boolean) {
        val rulePkg = activeContext.value.matchedRule?.packageName
        if (enabled) {
            _laserSuppressedPackages.value = if (rulePkg != null) {
                _laserSuppressedPackages.value - rulePkg
            } else {
                emptySet()
            }
        } else if (rulePkg != null) {
            _laserSuppressedPackages.value = _laserSuppressedPackages.value + rulePkg
        }
    }

    fun dispatchTrigger(trigger: InputTrigger): MappedAction? {
        val ctx = activeContext.value
        val action = ctx.effectiveMappings[trigger] ?: return null
        if (!isActionSupportedOnDevice(action)) return null
        val now = SystemClock.elapsedRealtime()
        val prev = lastTriggerDispatchMs[trigger]
        if (prev != null && (now - prev) < 120L) {
            return null
        }
        val targetPkg = ctx.effectiveTargetApps[trigger]
        return if (executeAction(action, targetPkg)) {
            lastTriggerDispatchMs[trigger] = now
            action
        } else {
            null
        }
    }

    fun dispatchTriggerForScope(profileKey: String, trigger: InputTrigger): MappedAction? {
        val mappings = _latestMappings.value
        val scoped = if (profileKey != "GLOBAL") {
            val match = mappings.firstOrNull { it.profileKey == profileKey && it.trigger == trigger }
            if (match != null) {
                if (!match.isEnabled) return null else match
            } else {
                mappings.firstOrNull { it.profileKey == "GLOBAL" && it.trigger == trigger && it.isEnabled }
            }
        } else {
            mappings.firstOrNull { it.profileKey == "GLOBAL" && it.trigger == trigger && it.isEnabled }
        } ?: return null

        if (!isActionSupportedOnDevice(scoped.action)) return null
        return if (executeAction(scoped.action, scoped.targetAppPackage)) scoped.action else null
    }

    fun requiresAccessibilityService(action: MappedAction): Boolean = when (action) {
        MappedAction.GLOBAL_BACK,
        MappedAction.GLOBAL_HOME,
        MappedAction.GLOBAL_RECENTS,
        MappedAction.NOTIFICATIONS_SHADE,
        MappedAction.SPLIT_SCREEN,
        MappedAction.LOCK_SCREEN,
        MappedAction.SCREENSHOT,
        MappedAction.CUSTOM_SWIPE_UP,
        MappedAction.CUSTOM_SWIPE_DOWN,
        MappedAction.SCROLL_PAGE_TOP -> true
        else -> false
    }

    private fun isActionSupportedOnDevice(action: MappedAction): Boolean = when (action) {
        MappedAction.LOCK_SCREEN, MappedAction.SCREENSHOT -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        else -> true
    }

    fun executeAction(action: MappedAction, targetAppPackage: String? = null): Boolean {
        if (!isActionSupportedOnDevice(action)) return false
        if (requiresAccessibilityService(action) && !_isAccessibilityServiceConnected.value) {
            return false
        }
        _lastExecutedAction.value = action.labelEs
        when (action) {
            MappedAction.MEDIA_PLAY_PAUSE -> {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val now = SystemClock.uptimeMillis()
                audioManager?.dispatchMediaKeyEvent(
                    KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0)
                )
                audioManager?.dispatchMediaKeyEvent(
                    KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0)
                )
            }

            MappedAction.VOLUME_UP -> {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                audioManager?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI,
                )
            }

            MappedAction.VOLUME_DOWN -> {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                audioManager?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI,
                )
            }

            MappedAction.TOGGLE_LASER_OVERLAY -> {
                val next = !activeContext.value.laserModeActive
                setLaserEnabledFromUi(next)
                scope.launch {
                    if (next) repository.setHybridOverlayEnabled(true)
                    repository.setActiveLaserMode(next)
                }
            }

            MappedAction.TOGGLE_SPOTLIGHT -> {
                scope.launch {
                    val next = !activeContext.value.spotlightModeActive
                    if (next) repository.setHybridOverlayEnabled(true)
                    repository.setActiveSpotlightMode(next)
                }
            }

            MappedAction.NEXT_POINTER_PRESET -> {
                scope.launch {
                    val list = repository.pointerPresets.first()
                    if (list.isNotEmpty()) {
                        val currentCtx = activeContext.value
                        val currentId = currentCtx.activePreset.id
                        val idx = list.indexOfFirst { it.id == currentId }
                        val nextPreset = list[(idx + 1) % list.size]
                        val matchedRule = currentCtx.matchedRule
                        if (matchedRule != null) {
                            repository.saveAppProfileRule(matchedRule.copy(pointerPresetId = nextPreset.id))
                        } else {
                            repository.setActivePointerPresetId(nextPreset.id)
                            repository.setActiveSmartModeName(null)
                        }
                    }
                }
            }

            MappedAction.LAUNCH_APP -> {
                val pkg = targetAppPackage
                if (!pkg.isNullOrBlank()) {
                    val launch = context.packageManager.getLaunchIntentForPackage(pkg)
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(launch) }
                    }
                }
            }

            MappedAction.GLOBAL_BACK,
            MappedAction.GLOBAL_HOME,
            MappedAction.GLOBAL_RECENTS,
            MappedAction.NOTIFICATIONS_SHADE,
            MappedAction.SPLIT_SCREEN,
            MappedAction.LOCK_SCREEN,
            MappedAction.SCREENSHOT,
            MappedAction.CUSTOM_SWIPE_UP,
            MappedAction.CUSTOM_SWIPE_DOWN,
            MappedAction.SCROLL_PAGE_TOP -> {
                _accessibilityActionRequests.tryEmit(action)
            }
        }
        return true
    }

    private data class RuleInputs(
        val presets: List<PointerPresetEntity>,
        val mappings: List<ButtonMappingEntity>,
        val rules: List<AppProfileRuleEntity>,
        val prefs: com.example.data.model.UserPreferences,
    )
}
