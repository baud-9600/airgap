package com.kongeskog.airgap

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Silent, DuraSpeed-safe foreground service that keeps [OfflineMonitor] alive while the phone
 * sits in Offline+ mode with the screen off for hours.
 *
 * Uses an IMPORTANCE_LOW silent channel so MuditaOS keeps the notification out of the status bar.
 */
class AirgapService : Service() {
    private var monitor: OfflineMonitor? = null
    private var lastNotifOffline: Boolean? = null

    override fun onCreate() {
        super.onCreate()
        AirgapStore.init(this)
        _running.value = true
        ensureChannel()
        val initialOffline = AirgapStore.data.value.activeSession != null
        lastNotifOffline = initialOffline
        startForeground(NOTIF_ID, buildNotification(initialOffline))

        monitor = OfflineMonitor(
            context = this,
            manualActiveProvider = { AirgapStore.data.value.manualActive },
            onSnapshot = { snap ->
                AirgapStore.onHardwareSnapshot(snap)
                updateNotificationIfNeeded(AirgapStore.data.value.activeSession != null)
            },
        ).also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AirgapStore.init(this)
        _running.value = true
        ensureChannel()
        monitor?.refresh()
        val offline = AirgapStore.data.value.activeSession != null
        lastNotifOffline = offline
        startForeground(NOTIF_ID, buildNotification(offline))
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        monitor?.stop()
        monitor = null
        _running.value = false
        super.onDestroy()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.service_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.service_channel_description)
                setSound(null, null)
                setShowBadge(false)
            },
        )
    }

    private fun updateNotificationIfNeeded(offline: Boolean) {
        if (lastNotifOffline == offline) return
        lastNotifOffline = offline
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIF_ID, buildNotification(offline))
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(offline: Boolean): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_airgap)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(
                getString(
                    if (offline) R.string.service_notif_offline else R.string.service_notif_online,
                ),
            )
            .setContentIntent(pi)
            .setOngoing(true)
            .setShowWhen(false)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "airgap_monitor"
        private const val NOTIF_ID = 101

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        fun ensureRunning(context: Context) {
            try {
                context.applicationContext.startForegroundService(
                    Intent(context.applicationContext, AirgapService::class.java),
                )
            } catch (_: Exception) {
                // On Android 12+, background FGS starts can be deferred until the activity resumes.
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        AirgapStore.init(context)
        AirgapStore.refreshHardware(context)
        AirgapService.ensureRunning(context)
    }
}

class AirgapApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AirgapStore.init(this)
        AirgapStore.refreshHardware(this)
        AirgapService.ensureRunning(this)
    }
}
