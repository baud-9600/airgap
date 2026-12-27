package com.kongeskog.airgap

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * Watches the Mudita Kompakt physical Offline+ hardware switch and Airplane Mode state.
 *
 * Uses both [ContentObserver] on `Settings.Global` keys (`LAST_HWSWITCH_STATE`, `HWSwitch_lock`,
 * `airplane_mode_on`) and a [BroadcastReceiver] on `ACTION_AIRPLANE_MODE_CHANGED` plus MuditaOS's
 * `ACTION_HWSWITCH_LOCKED` / `ACTION_HWSWITCH_UNLOCKED` broadcasts for instantaneous detection.
 */
class OfflineMonitor(
    context: Context,
    private val manualActiveProvider: () -> Boolean,
    private val onSnapshot: (HardwareSnapshot) -> Unit,
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var started = false

    private val delayedRefresh = Runnable { refresh() }

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            refresh()
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            refresh()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_HWSWITCH_LOCKED -> lastBroadcastHwLocked = true
                ACTION_HWSWITCH_UNLOCKED -> lastBroadcastHwLocked = false
            }
            refresh()
            // Re-read shortly after broadcast in case Settings.Global settles asynchronously.
            handler.removeCallbacks(delayedRefresh)
            handler.postDelayed(delayedRefresh, 200L)
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun start() {
        if (started) {
            refresh()
            return
        }
        started = true

        val cr = appContext.contentResolver
        listOf(
            Settings.Global.getUriFor(KEY_LAST_HWSWITCH_STATE),
            Settings.Global.getUriFor(KEY_HWSWITCH_LOCK),
            Settings.Global.getUriFor(Settings.Global.AIRPLANE_MODE_ON),
        ).forEach { uri ->
            if (uri != null) {
                try {
                    cr.registerContentObserver(uri, false, observer)
                } catch (_: Exception) {
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(ACTION_HWSWITCH_LOCKED)
            addAction(ACTION_HWSWITCH_UNLOCKED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                appContext.registerReceiver(receiver, filter)
            }
        } catch (_: Exception) {
        }

        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        handler.removeCallbacks(delayedRefresh)
        try {
            appContext.contentResolver.unregisterContentObserver(observer)
        } catch (_: Exception) {
        }
        try {
            appContext.unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
    }

    fun refresh() {
        onSnapshot(readSnapshot(appContext, manualActiveProvider()))
    }

    companion object {
        const val KEY_LAST_HWSWITCH_STATE = "LAST_HWSWITCH_STATE"
        const val KEY_HWSWITCH_LOCK = "HWSwitch_lock"
        const val ACTION_HWSWITCH_LOCKED = "android.intent.action.ACTION_HWSWITCH_LOCKED"
        const val ACTION_HWSWITCH_UNLOCKED = "android.intent.action.ACTION_HWSWITCH_UNLOCKED"

        @Volatile
        private var lastBroadcastHwLocked: Boolean = false

        fun readSnapshot(
            context: Context,
            manualActive: Boolean = false,
            broadcastHwLocked: Boolean = lastBroadcastHwLocked,
        ): HardwareSnapshot {
            val cr = context.contentResolver
            val lastHw = safeGlobalInt(cr, KEY_LAST_HWSWITCH_STATE)
            val hwLock = safeGlobalInt(cr, KEY_HWSWITCH_LOCK)
            val airplane = safeGlobalInt(cr, Settings.Global.AIRPLANE_MODE_ON)
            return HardwareSnapshot(
                lastHwSwitchState = lastHw,
                hwSwitchLock = hwLock,
                airplaneModeOn = airplane,
                manualActive = manualActive,
                broadcastHwLocked = broadcastHwLocked,
                updatedAtMs = System.currentTimeMillis(),
            )
        }

        private fun safeGlobalInt(cr: android.content.ContentResolver, key: String): Int = try {
            Settings.Global.getInt(cr, key, 0)
        } catch (_: Exception) {
            0
        }
    }
}
