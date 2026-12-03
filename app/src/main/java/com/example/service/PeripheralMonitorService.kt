package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.NexusHidApp
import com.example.R
import com.example.bluetooth.LivePeripheralState
import com.example.data.model.PeripheralDeviceEntity
import com.example.data.model.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class PeripheralMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val notifiedLowBatteryDevices = mutableSetOf<String>()
    @Volatile
    private var lastNotifState: Triple<String?, Int?, Int>? = null
    @Volatile
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels(this)
        val app = application as? NexusHidApp ?: return
        val engine = app.container.bluetoothEngine
        val repo = app.container.repository
        engine.startMonitoring()

        scope.launch {
            combine(engine.livePeripherals, repo.devices, repo.userPreferences) { peripherals, savedDevices, prefs ->
                resolveConnectedDevices(peripherals, savedDevices, prefs) to prefs
            }.collect { (connected, prefs) ->
                val primary = connected.firstOrNull { it.isPrimary } ?: connected.firstOrNull()
                val nextNotifState = Triple(primary?.displayName, primary?.batteryLevel, connected.size)
                if (nextNotifState != lastNotifState) {
                    lastNotifState = nextNotifState
                    if (foregroundStarted) {
                        updateForegroundNotification(primary?.displayName, primary?.batteryLevel, connected.size)
                    }
                }

                if (prefs.lowBatteryAlertsEnabled) {
                    connected.forEach { dev ->
                        val lvl = dev.batteryLevel
                        if (lvl != null && lvl <= prefs.lowBatteryThreshold) {
                            if (notifiedLowBatteryDevices.add(dev.address)) {
                                postLowBatteryAlert(dev.address, dev.displayName, lvl)
                            }
                        } else if (lvl != null && lvl > prefs.lowBatteryThreshold + 5) {
                            notifiedLowBatteryDevices.remove(dev.address)
                        }
                    }
                } else {
                    notifiedLowBatteryDevices.clear()
                }
            }
        }
    }

    private fun resolveConnectedDevices(
        liveMap: Map<String, LivePeripheralState>,
        savedDevices: List<PeripheralDeviceEntity>,
        prefs: UserPreferences,
    ): List<LivePeripheralState> {
        val savedByAddr = savedDevices.associateBy { it.address.uppercase() }
        val hidPrimary = prefs.preferredHidPrimary?.uppercase()
        val hasHidPrimary = !hidPrimary.isNullOrBlank() && liveMap.containsKey(hidPrimary)
        val anySavedPrimary = !hasHidPrimary && savedDevices.any {
            it.isPrimary && it.address.uppercase() !in prefs.forgottenAddresses
        }
        return liveMap.values
            .filter { it.address.uppercase() !in prefs.forgottenAddresses && it.isConnectedOrActive }
            .map { live ->
                val addr = live.address.uppercase()
                val saved = savedByAddr[addr]
                val effectiveAlias = saved?.alias?.takeIf { it.isNotBlank() } ?: live.alias
                val effectivePrimary = when {
                    hasHidPrimary -> addr == hidPrimary
                    anySavedPrimary -> saved?.isPrimary == true
                    else -> live.isPrimary
                }
                live.copy(
                    alias = effectiveAlias,
                    isPrimary = effectivePrimary,
                    batteryLevel = live.batteryLevel ?: saved?.lastBatteryLevel,
                )
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            foregroundStarted = false
            (application as? NexusHidApp)?.let { app ->
                scope.launch { app.container.repository.setBackgroundTelemetryEnabled(false) }
            }
            stopSelf()
            return START_NOT_STICKY
        }

        val currentState = lastNotifState ?: run {
            val devices = (application as? NexusHidApp)
                ?.container?.bluetoothEngine?.livePeripherals?.value?.values.orEmpty()
            val connected = devices.filter { it.isConnectedOrActive }
            val primary = connected.firstOrNull { it.isPrimary } ?: connected.firstOrNull()
            Triple(primary?.displayName, primary?.batteryLevel, connected.size)
        }
        lastNotifState = currentState
        val notification = buildTelemetryNotification(
            primaryName = currentState.first,
            battery = currentState.second,
            connectedCount = currentState.third,
        )
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID_TELEMETRY,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                )
            } else {
                startForeground(NOTIFICATION_ID_TELEMETRY, notification)
            }
        }.isSuccess

        if (!started) {
            foregroundStarted = false
            (application as? NexusHidApp)?.let { app ->
                scope.launch { app.container.repository.setBackgroundTelemetryEnabled(false) }
            }
            stopSelf()
            return START_NOT_STICKY
        }
        foregroundStarted = true
        lastNotifState?.let { latest ->
            updateForegroundNotification(latest.first, latest.second, latest.third)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        foregroundStarted = false
        super.onDestroy()
        scope.cancel()
    }

    private fun updateForegroundNotification(name: String?, battery: Int?, connectedCount: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(NOTIFICATION_ID_TELEMETRY, buildTelemetryNotification(name, battery, connectedCount))
    }

    private fun buildTelemetryNotification(
        primaryName: String?,
        battery: Int?,
        connectedCount: Int,
    ): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val contentText = when {
            primaryName != null && battery != null -> "$primaryName: $battery% batería ($connectedCount activos)"
            primaryName != null -> "$primaryName conectado ($connectedCount activos)"
            else -> "Escuchando telemetría HID y niveles de batería"
        }

        return NotificationCompat.Builder(this, CHANNEL_TELEMETRY)
            .setSmallIcon(R.drawable.ic_stat_nexushid)
            .setContentTitle("NexusHID Telemetría Activa")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun postLowBatteryAlert(address: String, deviceName: String, level: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            address.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alert = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_nexushid)
            .setContentTitle("Batería baja en $deviceName")
            .setContentText("Nivel actual: $level%. Conecta el cargador pronto.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        val notificationId = NOTIFICATION_ID_ALERT_BASE + (address.hashCode() and 0x0FFF)
        nm.notify(notificationId, alert)
    }

    companion object {
        const val CHANNEL_TELEMETRY = "nexushid_telemetry"
        const val CHANNEL_ALERTS = "nexushid_alerts"
        private const val NOTIFICATION_ID_TELEMETRY = 4010
        private const val NOTIFICATION_ID_ALERT_BASE = 5000

        fun ensureNotificationChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                val telemetry = NotificationChannel(
                    CHANNEL_TELEMETRY,
                    context.getString(R.string.notification_channel_telemetry_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.notification_channel_telemetry_desc)
                }
                val alerts = NotificationChannel(
                    CHANNEL_ALERTS,
                    context.getString(R.string.notification_channel_alerts_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = context.getString(R.string.notification_channel_alerts_desc)
                }
                nm.createNotificationChannel(telemetry)
                nm.createNotificationChannel(alerts)
            }
        }
    }
}
