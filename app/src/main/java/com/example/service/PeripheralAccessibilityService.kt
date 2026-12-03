package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.example.NexusHidApp
import com.example.data.model.InputTrigger
import com.example.data.model.MappedAction
import com.example.pointer.ActiveProfileContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

class PeripheralAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var overlayView: HybridPointerHudOverlayView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var spotlightView: SpotlightOverlayView? = null
    private var spotlightZoneIndex: Int = 1 // 0 = Top, 1 = Center, 2 = Bottom

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val app = application as? NexusHidApp ?: return
        val orchestrator = app.container.profileOrchestrator
        orchestrator.setAccessibilityServiceConnected(true)

        serviceScope.launch {
            orchestrator.activeContext.collectLatest { ctx ->
                syncOverlay(ctx)
                syncSpotlight(ctx)
            }
        }

        serviceScope.launch {
            orchestrator.accessibilityActionRequests.collect { action ->
                performMappedAccessibilityAction(action)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (event.className?.toString() == "android.widget.Toast") return
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank() && !isTransientSystemOrImePackage(pkg)) {
                val app = application as? NexusHidApp
                app?.container?.profileOrchestrator?.onForegroundPackageChanged(pkg)
            }
        }
    }

    private fun isTransientSystemOrImePackage(pkg: String): Boolean {
        if (pkg == "com.android.systemui" ||
            pkg == "android" ||
            pkg == "com.google.android.permissioncontroller" ||
            pkg == "com.android.permissioncontroller" ||
            pkg == "com.android.intentresolver" ||
            pkg == "com.android.packageinstaller" ||
            pkg == "com.google.android.packageinstaller" ||
            pkg == "com.android.ext.services"
        ) {
            return true
        }
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val isIme = runCatching {
            imm?.enabledInputMethodList?.any { it.packageName == pkg } == true
        }.getOrDefault(false)
        return isIme
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return super.onKeyEvent(null)
        val trigger = mapExternalKeyToTrigger(event) ?: return super.onKeyEvent(event)
        val orchestrator = (application as? NexusHidApp)?.container?.profileOrchestrator
            ?: return super.onKeyEvent(event)

        if (!orchestrator.activeContext.value.effectiveMappings.containsKey(trigger)) {
            return super.onKeyEvent(event)
        }

        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    orchestrator.dispatchTrigger(trigger)
                }
                true
            }
            KeyEvent.ACTION_UP -> true
            else -> super.onKeyEvent(event)
        }
    }

    override fun onInterrupt() {
        removeOverlay()
        removeSpotlight()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        clampOverlayToScreen()
        spotlightView?.invalidate()
    }

    private data class OverlaySafeMargins(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    )

    private fun overlaySafeMarginsPx(): OverlaySafeMargins {
        val density = resources.displayMetrics.density
        val pad = (8f * density).toInt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager?.currentWindowMetrics
            if (metrics != null) {
                val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                return OverlaySafeMargins(
                    left = insets.left + pad,
                    top = insets.top + pad,
                    right = insets.right + pad,
                    bottom = insets.bottom + pad,
                )
            }
        }
        val verticalFallback = (32f * density).toInt()
        return OverlaySafeMargins(
            left = pad,
            top = verticalFallback,
            right = pad,
            bottom = verticalFallback,
        )
    }

    private fun clampOverlayToScreen() {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val params = overlayParams ?: return
        val margins = overlaySafeMarginsPx()
        val (screenW, screenH) = currentScreenSizePx()
        val effectiveW = if (view.width > 0) view.width else view.measuredWidth
        val effectiveH = if (view.height > 0) view.height else view.measuredHeight
        val maxX = (screenW - effectiveW - margins.right).coerceAtLeast(margins.left)
        val maxY = (screenH - effectiveH - margins.bottom).coerceAtLeast(margins.top)
        val clampedX = params.x.coerceIn(margins.left, maxX)
        val clampedY = params.y.coerceIn(margins.top, maxY)
        if (clampedX != params.x || clampedY != params.y) {
            params.x = clampedX
            params.y = clampedY
            runCatching { wm.updateViewLayout(view, params) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        removeOverlay()
        removeSpotlight()
        val app = application as? NexusHidApp
        app?.container?.profileOrchestrator?.setAccessibilityServiceConnected(false)
        serviceScope.cancel()
    }

    private fun mapExternalKeyToTrigger(event: KeyEvent): InputTrigger? {
        val isGamepadOnly = (event.isFromSource(InputDevice.SOURCE_GAMEPAD) ||
            event.isFromSource(InputDevice.SOURCE_JOYSTICK)) &&
            !event.isFromSource(InputDevice.SOURCE_MOUSE)
        if (isGamepadOnly) return null

        val fromMouseOrHid = event.isFromSource(InputDevice.SOURCE_MOUSE) ||
            event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE) ||
            event.isFromSource(InputDevice.SOURCE_TOUCHPAD)

        if (!fromMouseOrHid) return null

        return when (event.keyCode) {
            KeyEvent.KEYCODE_FORWARD, KeyEvent.KEYCODE_BUTTON_5 -> InputTrigger.SIDE_FORWARD
            KeyEvent.KEYCODE_BUTTON_4 -> InputTrigger.SIDE_BACK
            KeyEvent.KEYCODE_BACK -> if (event.isFromSource(InputDevice.SOURCE_MOUSE)) InputTrigger.SIDE_BACK else null
            KeyEvent.KEYCODE_BUTTON_3 -> InputTrigger.MIDDLE_CLICK
            else -> null
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun syncOverlay(ctx: ActiveProfileContext) {
        val shouldShow = ctx.hybridOverlayEnabled || ctx.laserModeActive
        if (!shouldShow) {
            removeOverlay()
            return
        }

        val wm = windowManager ?: return
        val density = resources.displayMetrics.density
        if (overlayView == null) {
            val (initW, _) = currentScreenSizePx()
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (initW - (210f * density).toInt()).coerceAtLeast((12f * density).toInt())
                y = (64f * density).toInt()
            }

            val view = HybridPointerHudOverlayView(this)
            view.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
                if ((right - left) != (oldRight - oldLeft)) {
                    clampOverlayToScreen()
                }
            }
            var downRawX = 0f
            var downRawY = 0f
            var initialX = 0
            var initialY = 0
            var dragging = false
            val dragThresholdPx = 6f * density

            view.setOnTouchListener { _, motionEvent ->
                val currentParams = overlayParams ?: return@setOnTouchListener false
                when (motionEvent.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = motionEvent.rawX
                        downRawY = motionEvent.rawY
                        initialX = currentParams.x
                        initialY = currentParams.y
                        dragging = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = motionEvent.rawX - downRawX
                        val dy = motionEvent.rawY - downRawY
                        if (abs(dx) > dragThresholdPx || abs(dy) > dragThresholdPx) {
                            dragging = true
                        }
                        if (dragging) {
                            val margins = overlaySafeMarginsPx()
                            val (screenW, screenH) = currentScreenSizePx()
                            val maxX = (screenW - view.width - margins.right).coerceAtLeast(margins.left)
                            val maxY = (screenH - view.height - margins.bottom).coerceAtLeast(margins.top)
                            currentParams.x = (initialX + dx.toInt()).coerceIn(margins.left, maxX)
                            currentParams.y = (initialY + dy.toInt()).coerceIn(margins.top, maxY)
                            runCatching { wm.updateViewLayout(view, currentParams) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!dragging) {
                            if (spotlightView != null) {
                                spotlightZoneIndex = (spotlightZoneIndex + 1) % 3
                                spotlightView?.updateZone(spotlightZoneIndex)
                                view.setSpotlightZoneHint(spotlightZoneIndex)
                            } else {
                                val orchestrator = (application as? NexusHidApp)?.container?.profileOrchestrator
                                orchestrator?.executeAction(MappedAction.NEXT_POINTER_PRESET)
                            }
                        }
                        true
                    }
                    else -> false
                }
            }

            runCatching {
                wm.addView(view, params)
                overlayView = view
                overlayParams = params
            }
        }
        overlayView?.updateContext(ctx, if (ctx.spotlightModeActive) spotlightZoneIndex else null)
        overlayView?.post { clampOverlayToScreen() }
    }

    private fun syncSpotlight(ctx: ActiveProfileContext) {
        if (!ctx.spotlightModeActive) {
            removeSpotlight()
            return
        }
        val wm = windowManager ?: return
        if (spotlightView == null) {
            val view = SpotlightOverlayView(this)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            runCatching {
                wm.addView(view, params)
                spotlightView = view
            }
        }
        spotlightView?.updateAccent(ctx.activePreset.colorArgb.toInt())
        spotlightView?.updateZone(spotlightZoneIndex)
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        overlayView = null
        overlayParams = null
        runCatching { windowManager?.removeView(view) }
    }

    private fun removeSpotlight() {
        val view = spotlightView ?: return
        spotlightView = null
        runCatching { windowManager?.removeView(view) }
    }

    private fun performMappedAccessibilityAction(action: MappedAction) {
        when (action) {
            MappedAction.GLOBAL_BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            MappedAction.GLOBAL_HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            MappedAction.GLOBAL_RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            MappedAction.NOTIFICATIONS_SHADE -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            MappedAction.SPLIT_SCREEN -> performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            MappedAction.LOCK_SCREEN -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                }
            }
            MappedAction.SCREENSHOT -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                }
            }
            MappedAction.CUSTOM_SWIPE_UP -> dispatchVerticalScrollGesture(scrollDownContent = false)
            MappedAction.CUSTOM_SWIPE_DOWN -> dispatchVerticalScrollGesture(scrollDownContent = true)
            MappedAction.SCROLL_PAGE_TOP -> dispatchChainedScrollTopGesture()
            else -> Unit
        }
    }

    private fun currentScreenSizePx(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager?.currentWindowMetrics?.bounds
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val metrics = resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    private fun dispatchVerticalScrollGesture(scrollDownContent: Boolean) {
        val invert = (application as? NexusHidApp)?.container?.profileOrchestrator?.isScrollInverted() == true
        val effectiveDown = if (invert) !scrollDownContent else scrollDownContent
        val (screenW, screenH) = currentScreenSizePx()
        val cx = screenW * 0.5f
        val startY = if (effectiveDown) screenH * 0.72f else screenH * 0.30f
        val endY = if (effectiveDown) screenH * 0.28f else screenH * 0.72f
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 260L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun dispatchChainedScrollTopGesture() {
        val (screenW, screenH) = currentScreenSizePx()
        val cx = screenW * 0.5f
        val path1 = Path().apply {
            moveTo(cx, screenH * 0.28f)
            lineTo(cx, screenH * 0.78f)
        }
        val path2 = Path().apply {
            moveTo(cx, screenH * 0.28f)
            lineTo(cx, screenH * 0.78f)
        }
        val stroke1 = GestureDescription.StrokeDescription(path1, 0L, 220L)
        val stroke2 = GestureDescription.StrokeDescription(path2, 260L, 220L)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke1)
            .addStroke(stroke2)
            .build()
        dispatchGesture(gesture, null, null)
    }

    private class HybridPointerHudOverlayView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private var currentCtx: ActiveProfileContext = ActiveProfileContext()
        private var spotlightZone: Int? = null
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(232, 28, 28, 30)
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 10, 132, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.25f * density
        }
        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, 10, 132, 255)
            style = Paint.Style.FILL
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(10, 132, 255)
            style = Paint.Style.FILL
        }
        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(245, 245, 247)
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                12.5f,
                context.resources.displayMetrics,
            )
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        fun updateContext(ctx: ActiveProfileContext, activeSpotlightZone: Int?) {
            currentCtx = ctx
            spotlightZone = if (ctx.spotlightModeActive) activeSpotlightZone else null
            val accent = ctx.activePreset.colorArgb.toInt()
            borderPaint.color = Color.argb(190, Color.red(accent), Color.green(accent), Color.blue(accent))
            haloPaint.color = Color.argb(72, Color.red(accent), Color.green(accent), Color.blue(accent))
            dotPaint.color = accent
            requestLayout()
            invalidate()
        }

        fun setSpotlightZoneHint(zone: Int) {
            spotlightZone = zone
            requestLayout()
            invalidate()
        }

        private fun maxAllowedWidthPx(): Int {
            val screenW = context.resources.displayMetrics.widthPixels
            return (screenW - (32f * density).toInt()).coerceAtLeast((140f * density).toInt())
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val label = buildLabel()
            val textW = textPaint.measureText(label)
            val desiredW = (textW + 46f * density).toInt().coerceAtLeast((116f * density).toInt())
            val width = desiredW.coerceAtMost(maxAllowedWidthPx())
            val metrics = textPaint.fontMetrics
            val textH = metrics.descent - metrics.ascent
            val height = (textH + 22f * density).toInt().coerceAtLeast((48f * density).toInt())
            setMeasuredDimension(width, height)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val inset = 1.5f * density
            val radius = height / 2f
            canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, bgPaint)
            canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, borderPaint)
            val dotX = 18f * density
            val cy = height / 2f
            if (currentCtx.laserModeActive) {
                canvas.drawCircle(dotX, cy, 9.5f * density, haloPaint)
            }
            canvas.drawCircle(dotX, cy, if (currentCtx.laserModeActive) 5f * density else 4f * density, dotPaint)
            val textMetrics = textPaint.fontMetrics
            val baselineY = cy - (textMetrics.ascent + textMetrics.descent) / 2f
            val textStartX = 32f * density
            val availableTextW = (width - textStartX - 14f * density).coerceAtLeast(16f * density)
            val ellipsized = TextUtils.ellipsize(
                buildLabel(),
                textPaint,
                availableTextW,
                TextUtils.TruncateAt.END,
            ).toString()
            canvas.drawText(ellipsized, textStartX, baselineY, textPaint)
        }

        private fun buildLabel(): String {
            val zoneTag = when (spotlightZone) {
                0 -> " • ARRIBA"
                1 -> " • CENTRO"
                2 -> " • ABAJO"
                else -> ""
            }
            val ruleLabel = currentCtx.matchedRule?.appDisplayName?.take(12)
            val presetLabel = currentCtx.activePreset.name.take(14)
            return when {
                currentCtx.laserModeActive && ruleLabel != null -> "Láser • $ruleLabel$zoneTag"
                currentCtx.laserModeActive -> "Láser • $presetLabel$zoneTag"
                ruleLabel != null -> "$ruleLabel • $presetLabel$zoneTag"
                else -> "$presetLabel$zoneTag"
            }
        }
    }

    private class SpotlightOverlayView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private var accentColor: Int = Color.rgb(10, 132, 255)
        private var zoneIndex: Int = 1 // 0 = Top, 1 = Center, 2 = Bottom
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
            color = Color.argb(185, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        }
        private var cachedWidth: Int = -1
        private var cachedHeight: Int = -1
        private var cachedZoneIndex: Int = -1

        fun updateAccent(color: Int) {
            if (accentColor != color) {
                accentColor = color
                ringPaint.color = Color.argb(
                    185,
                    Color.red(accentColor),
                    Color.green(accentColor),
                    Color.blue(accentColor),
                )
                invalidate()
            }
        }

        fun updateZone(zone: Int) {
            val normalized = zone.coerceIn(0, 2)
            if (zoneIndex != normalized) {
                zoneIndex = normalized
                invalidate()
            }
        }

        private fun ensureSpotlightShader(w: Int, h: Int): Boolean {
            if (w <= 0 || h <= 0) return false
            if (w == cachedWidth && h == cachedHeight && zoneIndex == cachedZoneIndex && fillPaint.shader != null) {
                return true
            }
            val cx = w / 2f
            val cy = when (zoneIndex) {
                0 -> h * 0.25f
                2 -> h * 0.72f
                else -> h * 0.45f
            }
            val focusRadius = (minOf(w, h) * 0.28f).coerceAtLeast(72f * density)
            fillPaint.shader = RadialGradient(
                cx,
                cy,
                focusRadius * 1.45f,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb(72, 0, 0, 0),
                    Color.argb(165, 0, 0, 0),
                ),
                floatArrayOf(0.55f, 0.85f, 1.0f),
                Shader.TileMode.CLAMP,
            )
            cachedWidth = w
            cachedHeight = h
            cachedZoneIndex = zoneIndex
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!ensureSpotlightShader(width, height)) return
            val cx = width / 2f
            val cy = when (zoneIndex) {
                0 -> height * 0.25f
                2 -> height * 0.72f
                else -> height * 0.45f
            }
            val focusRadius = (minOf(width, height) * 0.28f).coerceAtLeast(72f * density)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
            canvas.drawCircle(cx, cy, focusRadius * 0.78f, ringPaint)
        }
    }
}
