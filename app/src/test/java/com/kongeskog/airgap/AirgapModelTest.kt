package com.kongeskog.airgap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirgapModelTest {

    @Test
    fun hardwareSnapshot_evaluatesSwitchAirplaneAndManualPriority() {
        val online = HardwareSnapshot(0, 0, 0, manualActive = false)
        assertFalse(online.hwSwitchOn)
        assertFalse(online.effectiveOffline(countAirplaneMode = true))
        assertNull(online.effectiveSource(countAirplaneMode = true))

        // LAST_HWSWITCH_STATE alone engages Offline+.
        val byLastState = HardwareSnapshot(lastHwSwitchState = 1, hwSwitchLock = 0, airplaneModeOn = 0)
        assertTrue(byLastState.hwSwitchOn)
        assertEquals(SessionSource.HARDWARE_SWITCH, byLastState.effectiveSource(countAirplaneMode = false))

        // HWSwitch_lock alone engages Offline+.
        val byLock = HardwareSnapshot(lastHwSwitchState = 0, hwSwitchLock = 1, airplaneModeOn = 0)
        assertTrue(byLock.hwSwitchOn)
        assertEquals(SessionSource.HARDWARE_SWITCH, byLock.effectiveSource(countAirplaneMode = false))

        // Airplane mode only counts when setting is enabled.
        val air = HardwareSnapshot(0, 0, airplaneModeOn = 1, manualActive = false)
        assertFalse(air.effectiveOffline(countAirplaneMode = false))
        assertNull(air.effectiveSource(countAirplaneMode = false))
        assertTrue(air.effectiveOffline(countAirplaneMode = true))
        assertEquals(SessionSource.AIRPLANE, air.effectiveSource(countAirplaneMode = true))

        // Priority: HARDWARE_SWITCH > AIRPLANE > MANUAL.
        val allOn = HardwareSnapshot(1, 1, 1, manualActive = true)
        assertEquals(SessionSource.HARDWARE_SWITCH, allOn.effectiveSource(countAirplaneMode = true))

        val airAndManual = HardwareSnapshot(0, 0, 1, manualActive = true)
        assertEquals(SessionSource.AIRPLANE, airAndManual.effectiveSource(countAirplaneMode = true))
        assertEquals(SessionSource.MANUAL, airAndManual.effectiveSource(countAirplaneMode = false))
    }

    @Test
    fun reconcileSignal_ignoresAccidentalFlickUnderMinDuration() {
        val t0 = 1_700_000_000_000L
        var data = AirgapData(settings = AirgapSettings(minSessionSeconds = 10))

        // Switch ON -> live session appears immediately.
        data = reconcileSignal(data, SessionSource.HARDWARE_SWITCH, nowMs = t0)
        assertNotNull(data.activeSession)
        assertEquals(t0, data.activeSession!!.startMs)

        // Switch OFF after 9.9 seconds -> accidental flick discarded.
        data = reconcileSignal(data, null, nowMs = t0 + 9_900L)
        assertNull(data.activeSession)
        assertTrue(data.sessions.isEmpty())
    }

    @Test
    fun reconcileSignal_recordsSessionAtOrAboveMinDurationAndSurvivesDuplicateSignals() {
        val t0 = 1_700_000_000_000L
        var data = AirgapData(settings = AirgapSettings(minSessionSeconds = 10))

        // Start via manual mode.
        data = reconcileSignal(data, SessionSource.MANUAL, nowMs = t0)
        val startedId = data.activeSession!!.id

        // Duplicate signal (e.g., reboot or service restart while still offline) preserves startMs.
        data = reconcileSignal(data, SessionSource.MANUAL, nowMs = t0 + 5_000L)
        assertEquals(startedId, data.activeSession!!.id)
        assertEquals(t0, data.activeSession!!.startMs)

        // Physical switch engages mid-session -> promotes source without splitting session.
        data = reconcileSignal(data, SessionSource.HARDWARE_SWITCH, nowMs = t0 + 6_000L)
        assertEquals(1, data.sessions.size)
        assertEquals(t0, data.activeSession!!.startMs)
        assertEquals(SessionSource.HARDWARE_SWITCH, data.activeSession!!.source)

        // Ends at exactly 10 seconds -> preserved as completed session.
        data = reconcileSignal(data, null, nowMs = t0 + 10_000L)
        assertNull(data.activeSession)
        assertEquals(1, data.sessions.size)
        assertEquals(t0 + 10_000L, data.sessions.single().endMs)
        assertEquals(SessionSource.HARDWARE_SWITCH, data.sessions.single().source)
    }

    @Test
    fun deleteCompletedSession_deletesCompletedOnly() {
        val t0 = 1_700_000_000_000L
        val completed = OfflineSession(1L, t0, t0 + 60_000L, SessionSource.HARDWARE_SWITCH)
        val active = OfflineSession(2L, t0 + 120_000L, null, SessionSource.MANUAL)
        val data = AirgapData(sessions = listOf(completed, active), nextSessionId = 3L)

        // Active session cannot be deleted while live.
        val unchanged = deleteCompletedSession(data, 2L)
        assertEquals(2, unchanged.sessions.size)

        // Completed session deletes cleanly.
        val afterDelete = deleteCompletedSession(data, 1L)
        assertEquals(1, afterDelete.sessions.size)
        assertEquals(2L, afterDelete.sessions.single().id)
    }

    @Test
    fun jsonCodec_roundTripsAllFieldsAndHandlesCorruptInput() {
        val t0 = 1_700_000_000_000L
        val original = AirgapData(
            sessions = listOf(
                OfflineSession(1L, t0, t0 + 3_600_000L, SessionSource.HARDWARE_SWITCH),
                OfflineSession(2L, t0 + 4_000_000L, t0 + 5_000_000L, SessionSource.AIRPLANE),
                OfflineSession(3L, t0 + 6_000_000L, null, SessionSource.MANUAL),
            ),
            settings = AirgapSettings(
                dailyGoalMinutes = 240,
                countAirplaneMode = true,
                minSessionSeconds = 15,
            ),
            nextSessionId = 4L,
            manualActive = true,
        )

        val encoded = AirgapJson.encode(original)
        val decoded = AirgapJson.decode(encoded)
        assertEquals(original, decoded)

        // Blank or malformed JSON falls back safely without throwing.
        assertEquals(AirgapData(), AirgapJson.decode(""))
        assertEquals(AirgapData(), AirgapJson.decode("{not-valid-json"))
    }

    @Test
    fun reconcileSignal_handlesRebootAndSanitizesDuplicateActiveSessions() {
        val t0 = 1_700_000_000_000L
        val corrupted = AirgapData(
            sessions = listOf(
                OfflineSession(1L, t0 - 3_600_000L, null, SessionSource.HARDWARE_SWITCH),
                OfflineSession(2L, t0, null, SessionSource.HARDWARE_SWITCH),
            ),
            nextSessionId = 3L,
        )

        // Reboot while Offline+ still ON: keeps only the latest active session without losing hours.
        val stillOffline = reconcileSignal(corrupted, SessionSource.HARDWARE_SWITCH, nowMs = t0 + 7_200_000L)
        assertEquals(1, stillOffline.sessions.size)
        assertEquals(2L, stillOffline.activeSession!!.id)
        assertEquals(t0, stillOffline.activeSession!!.startMs)

        // Reboot after switch turned OFF while powered down: cleanly closes the active session.
        val closedOnBoot = reconcileSignal(stillOffline, null, nowMs = t0 + 10_800_000L)
        assertNull(closedOnBoot.activeSession)
        assertEquals(1, closedOnBoot.sessions.size)
        assertEquals(t0 + 10_800_000L, closedOnBoot.sessions.single().endMs)
    }
}
