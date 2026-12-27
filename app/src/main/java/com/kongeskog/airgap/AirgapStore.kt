package com.kongeskog.airgap

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream

/**
 * Thread-safe persistent store backed by an atomically written JSON file (`airgap_data.json`)
 * in `context.filesDir`. Coordinates hardware switch signals, manual sessions, and settings.
 */
object AirgapStore {
    private const val FILE_NAME = "airgap_data.json"
    private const val TMP_NAME = "airgap_data.json.tmp"

    private val lock = Any()
    @Volatile private var initialized = false
    private lateinit var dataFile: File
    private lateinit var tmpFile: File

    private val _data = MutableStateFlow(AirgapData())
    val data: StateFlow<AirgapData> = _data.asStateFlow()

    private val _hardware = MutableStateFlow(HardwareSnapshot())
    val hardware: StateFlow<HardwareSnapshot> = _hardware.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val dir = context.applicationContext.filesDir
            dataFile = File(dir, FILE_NAME)
            tmpFile = File(dir, TMP_NAME)
            val loaded = loadFromDisk().let {
                it.copy(
                    manualActive = false,
                    settings = it.settings.copy(countAirplaneMode = false),
                )
            }
            _data.value = loaded
            _hardware.value = OfflineMonitor.readSnapshot(context.applicationContext, manualActive = false)
            initialized = true
        }
    }

    /** Re-reads Settings.Global immediately and reconciles the session state. */
    fun refreshHardware(context: Context, nowMs: Long = System.currentTimeMillis()) {
        init(context)
        val snap = OfflineMonitor.readSnapshot(context.applicationContext, _data.value.manualActive)
        onHardwareSnapshot(snap, nowMs)
    }

    fun onHardwareSnapshot(snapshot: HardwareSnapshot, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val current = _data.value
            val mergedSnapshot = snapshot.copy(manualActive = current.manualActive, updatedAtMs = nowMs)
            _hardware.value = mergedSnapshot
            val signal = mergedSnapshot.effectiveSource(current.settings.countAirplaneMode)
            val next = reconcileSignal(current, signal, nowMs)
            if (next != current) {
                commitLocked(next)
            }
        }
    }

    fun setManualActive(active: Boolean, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val current = _data.value
            val updatedSnap = _hardware.value.copy(manualActive = active, updatedAtMs = nowMs)
            _hardware.value = updatedSnap
            val withManual = current.copy(manualActive = active)
            val signal = updatedSnap.effectiveSource(withManual.settings.countAirplaneMode)
            val next = reconcileSignal(withManual, signal, nowMs)
            if (next != current) {
                commitLocked(next)
            }
        }
    }

    fun setDailyGoalMinutes(minutes: Int) {
        synchronized(lock) {
            val clamped = minutes.coerceIn(1, 24 * 60)
            val current = _data.value
            if (current.settings.dailyGoalMinutes == clamped) return
            commitLocked(current.copy(settings = current.settings.copy(dailyGoalMinutes = clamped)))
        }
    }

    fun setCountAirplaneMode(enabled: Boolean, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val current = _data.value
            val updated = current.copy(settings = current.settings.copy(countAirplaneMode = enabled))
            val signal = _hardware.value.effectiveSource(enabled)
            val reconciled = reconcileSignal(updated, signal, nowMs)
            if (reconciled != current) {
                commitLocked(reconciled)
            }
        }
    }

    fun deleteSession(sessionId: Long) {
        synchronized(lock) {
            val current = _data.value
            val next = deleteCompletedSession(current, sessionId)
            if (next != current) {
                commitLocked(next)
            }
        }
    }

    private fun commitLocked(next: AirgapData) {
        _data.value = next
        if (initialized) {
            saveToDiskAtomic(next)
        }
    }

    private fun loadFromDisk(): AirgapData {
        return try {
            if (!dataFile.exists()) return AirgapData()
            AirgapJson.decode(dataFile.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            AirgapData()
        }
    }

    private fun saveToDiskAtomic(data: AirgapData) {
        try {
            val bytes = AirgapJson.encode(data).toByteArray(Charsets.UTF_8)
            FileOutputStream(tmpFile).use { out ->
                out.write(bytes)
                out.flush()
                try {
                    out.fd.sync()
                } catch (_: Exception) {
                }
            }
            if (!tmpFile.renameTo(dataFile)) {
                dataFile.writeBytes(bytes)
                tmpFile.delete()
            }
        } catch (_: Exception) {
            // Keep in-memory state consistent even if disk write transiently fails.
        }
    }
}
