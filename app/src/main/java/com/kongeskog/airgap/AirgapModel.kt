package com.kongeskog.airgap

import androidx.annotation.StringRes
import org.json.JSONArray
import org.json.JSONObject

val GOAL_PRESETS_MINUTES = listOf(30, 60, 120, 240, 360, 480)
const val DEFAULT_DAILY_GOAL_MINUTES = 120
const val DEFAULT_MIN_SESSION_SECONDS = 10

enum class SessionSource(
    val wire: String,
    val shortTag: String,
    @StringRes val displayNameRes: Int,
) {
    HARDWARE_SWITCH("HARDWARE_SWITCH", "HW", R.string.source_hardware_switch),
    AIRPLANE("AIRPLANE", "AIR", R.string.source_airplane),
    MANUAL("MANUAL", "MAN", R.string.source_manual),
    ;

    companion object {
        fun fromWire(value: String?): SessionSource =
            entries.firstOrNull { it.wire == value } ?: HARDWARE_SWITCH
    }
}

data class OfflineSession(
    val id: Long,
    val startMs: Long,
    val endMs: Long? = null,
    val source: SessionSource = SessionSource.HARDWARE_SWITCH,
) {
    val isActive: Boolean get() = endMs == null

    fun durationMs(nowMs: Long): Long = ((endMs ?: nowMs) - startMs).coerceAtLeast(0L)
}

data class AirgapSettings(
    val dailyGoalMinutes: Int = DEFAULT_DAILY_GOAL_MINUTES,
    val countAirplaneMode: Boolean = false,
    val minSessionSeconds: Int = DEFAULT_MIN_SESSION_SECONDS,
)

data class HardwareSnapshot(
    val lastHwSwitchState: Int = 0,
    val hwSwitchLock: Int = 0,
    val airplaneModeOn: Int = 0,
    val manualActive: Boolean = false,
    val broadcastHwLocked: Boolean = false,
    val updatedAtMs: Long = 0L,
) {
    val hwSwitchOn: Boolean get() = lastHwSwitchState != 0 || hwSwitchLock != 0 || broadcastHwLocked
    val airplaneOn: Boolean get() = airplaneModeOn != 0

    fun effectiveOffline(countAirplaneMode: Boolean): Boolean =
        hwSwitchOn || (countAirplaneMode && airplaneOn) || manualActive

    fun effectiveSource(countAirplaneMode: Boolean): SessionSource? = when {
        hwSwitchOn -> SessionSource.HARDWARE_SWITCH
        countAirplaneMode && airplaneOn -> SessionSource.AIRPLANE
        manualActive -> SessionSource.MANUAL
        else -> null
    }
}

data class AirgapData(
    val sessions: List<OfflineSession> = emptyList(),
    val settings: AirgapSettings = AirgapSettings(),
    val nextSessionId: Long = 1L,
    val manualActive: Boolean = false,
) {
    val activeSession: OfflineSession? get() = sessions.lastOrNull { it.isActive }
}

/**
 * Pure state-transition reducer that reconciles the persisted session list against the current
 * effective offline signal (`HARDWARE_SWITCH`, `AIRPLANE`, `MANUAL`, or `null` when online).
 *
 * - Starts a new active session when transitioning online -> offline.
 * - Keeps an existing active session intact across duplicate signals or reboots; promotes source
 *   to [SessionSource.HARDWARE_SWITCH] if the physical switch engages mid-session.
 * - Closes an active session when transitioning offline -> online, discarding accidental flicks
 *   shorter than [AirgapSettings.minSessionSeconds].
 */
fun reconcileSignal(
    data: AirgapData,
    signalSource: SessionSource?,
    nowMs: Long,
): AirgapData {
    // Sanitize: keep at most one active session (the most recent one) if corrupted data existed.
    val activeSessions = data.sessions.filter { it.isActive }
    val sanitizedSessions = if (activeSessions.size > 1) {
        val keepId = activeSessions.last().id
        data.sessions.filter { !it.isActive || it.id == keepId }
    } else {
        data.sessions
    }
    val active = sanitizedSessions.lastOrNull { it.isActive }

    if (signalSource != null) {
        if (active == null) {
            val id = maxOf(data.nextSessionId, (sanitizedSessions.maxOfOrNull { it.id } ?: 0L) + 1L)
            val created = OfflineSession(
                id = id,
                startMs = nowMs,
                endMs = null,
                source = signalSource,
            )
            return data.copy(
                sessions = sanitizedSessions + created,
                nextSessionId = id + 1L,
            )
        }
        // Already active: keep startMs untouched, promote source if physical switch engaged.
        val promoted = if (
            signalSource == SessionSource.HARDWARE_SWITCH &&
            active.source != SessionSource.HARDWARE_SWITCH
        ) {
            active.copy(source = SessionSource.HARDWARE_SWITCH)
        } else {
            active
        }
        if (promoted == active && sanitizedSessions === data.sessions) return data
        return data.copy(
            sessions = sanitizedSessions.map { if (it.id == active.id) promoted else it },
        )
    }

    // Signal is online (null).
    if (active == null) {
        return if (sanitizedSessions === data.sessions) data else data.copy(sessions = sanitizedSessions)
    }

    val minDurationMs = data.settings.minSessionSeconds.coerceAtLeast(0) * 1000L
    val elapsedMs = (nowMs - active.startMs).coerceAtLeast(0L)
    val updatedSessions = if (elapsedMs < minDurationMs) {
        // Discard ultra-short accidental switch flick.
        sanitizedSessions.filterNot { it.id == active.id }
    } else {
        val closed = active.copy(endMs = maxOf(nowMs, active.startMs))
        sanitizedSessions.map { if (it.id == active.id) closed else it }
    }
    return data.copy(sessions = updatedSessions)
}

/** Removes a completed session by [sessionId]. Active sessions cannot be deleted while live. */
fun deleteCompletedSession(data: AirgapData, sessionId: Long): AirgapData {
    val target = data.sessions.firstOrNull { it.id == sessionId } ?: return data
    if (target.isActive) return data
    return data.copy(sessions = data.sessions.filterNot { it.id == sessionId })
}

/** Pure JSON codec for [AirgapData], usable on both Android and JVM unit tests. */
object AirgapJson {
    private const val SCHEMA_VERSION = 1

    fun encode(data: AirgapData): String {
        val root = JSONObject()
        root.put("version", SCHEMA_VERSION)
        root.put("nextSessionId", data.nextSessionId)
        root.put("manualActive", data.manualActive)

        val settingsObj = JSONObject().apply {
            put("dailyGoalMinutes", data.settings.dailyGoalMinutes)
            put("countAirplaneMode", data.settings.countAirplaneMode)
            put("minSessionSeconds", data.settings.minSessionSeconds)
        }
        root.put("settings", settingsObj)

        val arr = JSONArray()
        for (s in data.sessions) {
            val obj = JSONObject().apply {
                put("id", s.id)
                put("startMs", s.startMs)
                if (s.endMs != null) put("endMs", s.endMs) else put("endMs", JSONObject.NULL)
                put("source", s.source.wire)
            }
            arr.put(obj)
        }
        root.put("sessions", arr)
        return root.toString()
    }

    fun decode(raw: String): AirgapData {
        if (raw.isBlank()) return AirgapData()
        return try {
            val root = JSONObject(raw)
            val settingsObj = root.optJSONObject("settings")
            val goal = (settingsObj?.optInt("dailyGoalMinutes", DEFAULT_DAILY_GOAL_MINUTES)
                ?: DEFAULT_DAILY_GOAL_MINUTES).coerceIn(1, 24 * 60)
            val countAirplane = settingsObj?.optBoolean("countAirplaneMode", false) ?: false
            val minSecs = (settingsObj?.optInt("minSessionSeconds", DEFAULT_MIN_SESSION_SECONDS)
                ?: DEFAULT_MIN_SESSION_SECONDS).coerceIn(0, 3600)

            val sessions = mutableListOf<OfflineSession>()
            val arr = root.optJSONArray("sessions")
            var maxId = 0L
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optLong("id", (i + 1).toLong())
                    val startMs = obj.optLong("startMs", -1L)
                    if (startMs < 0L) continue
                    val endMs = if (obj.isNull("endMs") || !obj.has("endMs")) {
                        null
                    } else {
                        obj.optLong("endMs", startMs).coerceAtLeast(startMs)
                    }
                    val source = SessionSource.fromWire(obj.optString("source", ""))
                    sessions.add(OfflineSession(id = id, startMs = startMs, endMs = endMs, source = source))
                    if (id > maxId) maxId = id
                }
            }

            val nextId = maxOf(root.optLong("nextSessionId", maxId + 1L), maxId + 1L)
            val manualActive = root.optBoolean("manualActive", false)

            AirgapData(
                sessions = sessions,
                settings = AirgapSettings(
                    dailyGoalMinutes = goal,
                    countAirplaneMode = countAirplane,
                    minSessionSeconds = minSecs,
                ),
                nextSessionId = nextId,
                manualActive = manualActive,
            )
        } catch (_: Exception) {
            AirgapData()
        }
    }
}
