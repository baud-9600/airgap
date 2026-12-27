package com.kongeskog.airgap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class AirgapStatsTest {
    private val utc = ZoneId.of("UTC")

    private fun ms(date: LocalDate, hour: Int, minute: Int = 0, second: Int = 0, zone: ZoneId = utc): Long =
        LocalDateTime.of(date.year, date.month, date.dayOfMonth, hour, minute, second)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    @Test
    fun midnightSplit_2230To0715SplitsInto90And435Minutes() {
        val day1 = LocalDate.of(2026, 6, 10)
        val day2 = day1.plusDays(1)
        val session = OfflineSession(
            id = 1L,
            startMs = ms(day1, 22, 30),
            endMs = ms(day2, 7, 15),
            source = SessionSource.HARDWARE_SWITCH,
        )

        val minutes = dailyTotalsMinutes(listOf(session), nowMs = ms(day2, 12, 0), zone = utc)
        assertEquals(2, minutes.size)
        assertEquals(90L, minutes[day1])
        assertEquals(435L, minutes[day2])
    }

    @Test
    fun midnightSplit_multiDaySessionSplitsAcrossThreeDays() {
        val d1 = LocalDate.of(2026, 6, 10)
        val d2 = d1.plusDays(1)
        val d3 = d1.plusDays(2)
        val session = OfflineSession(
            id = 1L,
            startMs = ms(d1, 23, 0),
            endMs = ms(d3, 1, 30),
            source = SessionSource.HARDWARE_SWITCH,
        )

        val minutes = dailyTotalsMinutes(listOf(session), nowMs = ms(d3, 12, 0), zone = utc)
        assertEquals(60L, minutes[d1])
        assertEquals(1440L, minutes[d2])
        assertEquals(90L, minutes[d3])
    }

    @Test
    fun midnightSplit_dstSpringForwardAndFallBackHandledExactly() {
        val ny = ZoneId.of("America/New_York")
        // Spring forward: 2026-03-08 is a 23-hour day in America/New_York.
        val springDay = LocalDate.of(2026, 3, 8)
        val springSession = OfflineSession(
            id = 1L,
            startMs = ms(springDay, 0, 0, zone = ny),
            endMs = ms(springDay.plusDays(1), 0, 0, zone = ny),
            source = SessionSource.HARDWARE_SWITCH,
        )
        val springMins = dailyTotalsMinutes(listOf(springSession), nowMs = ms(springDay.plusDays(1), 12, 0, zone = ny), zone = ny)
        assertEquals(23L * 60L, springMins[springDay])

        // Fall back: 2026-11-01 is a 25-hour day in America/New_York.
        val fallDay = LocalDate.of(2026, 11, 1)
        val fallSession = OfflineSession(
            id = 2L,
            startMs = ms(fallDay, 0, 0, zone = ny),
            endMs = ms(fallDay.plusDays(1), 0, 0, zone = ny),
            source = SessionSource.HARDWARE_SWITCH,
        )
        val fallMins = dailyTotalsMinutes(listOf(fallSession), nowMs = ms(fallDay.plusDays(1), 12, 0, zone = ny), zone = ny)
        assertEquals(25L * 60L, fallMins[fallDay])
    }

    @Test
    fun midnightSplit_activeSessionUsesNowMs() {
        val d1 = LocalDate.of(2026, 6, 10)
        val d2 = d1.plusDays(1)
        val active = OfflineSession(
            id = 1L,
            startMs = ms(d1, 23, 30),
            endMs = null,
            source = SessionSource.HARDWARE_SWITCH,
        )

        val minutes = dailyTotalsMinutes(listOf(active), nowMs = ms(d2, 0, 45), zone = utc)
        assertEquals(30L, minutes[d1])
        assertEquals(45L, minutes[d2])
    }

    @Test
    fun streaks_currentAndBestHandleInProgressTodayGrace() {
        val today = LocalDate.of(2026, 6, 15)
        val goalMs = 120L * 60_000L

        // Yesterday and 2 days ago met goal; today still in progress (30m).
        val totalsInProgress = mapOf(
            today.minusDays(2) to goalMs,
            today.minusDays(1) to goalMs + 10_000L,
            today to 30L * 60_000L,
        )
        val inProgress = computeStreaks(totalsInProgress, today, dailyGoalMinutes = 120)
        assertEquals(2, inProgress.current)
        assertEquals(2, inProgress.best)

        // Once today hits goal, current streak becomes 3.
        val totalsTodayMet = totalsInProgress + (today to goalMs)
        val todayMet = computeStreaks(totalsTodayMet, today, dailyGoalMinutes = 120)
        assertEquals(3, todayMet.current)
        assertEquals(3, todayMet.best)

        // Missed yesterday breaks current streak, while preserving historical best.
        val totalsBroken = mapOf(
            today.minusDays(6) to goalMs,
            today.minusDays(5) to goalMs,
            today.minusDays(4) to goalMs,
            today.minusDays(3) to goalMs,
            today.minusDays(1) to 15L * 60_000L,
            today to 20L * 60_000L,
        )
        val broken = computeStreaks(totalsBroken, today, dailyGoalMinutes = 120)
        assertEquals(0, broken.current)
        assertEquals(4, broken.best)
    }

    @Test
    fun ranks_allSevenTiersAndProgressFraction() {
        fun hours(h: Double) = (h * 3_600_000.0).toLong()

        val r0 = computeRankProgress(hours(0.0))
        assertEquals(AirgapRank.FIRST_STATIC, r0.current)
        assertEquals(AirgapRank.QUIET_HOUR, r0.next)
        assertEquals(0f, r0.fraction, 0.001f)
        assertEquals(5.0, r0.hoursRemaining, 0.001)

        val r10 = computeRankProgress(hours(10.0))
        assertEquals(AirgapRank.QUIET_HOUR, r10.current)
        assertEquals(AirgapRank.SIGNAL_DRIFT, r10.next)
        assertEquals(0.5f, r10.fraction, 0.001f)
        assertEquals(5.0, r10.hoursRemaining, 0.001)

        assertEquals(AirgapRank.SIGNAL_DRIFT, computeRankProgress(hours(15.0)).current)
        assertEquals(AirgapRank.RADIO_SILENCE, computeRankProgress(hours(40.0)).current)
        assertEquals(AirgapRank.DEAD_AIR, computeRankProgress(hours(100.0)).current)
        assertEquals(AirgapRank.FARADAY, computeRankProgress(hours(250.0)).current)

        val maxRank = computeRankProgress(hours(500.0))
        assertEquals(AirgapRank.OFF_GRID_GHOST, maxRank.current)
        assertNull(maxRank.next)
        assertEquals(1f, maxRank.fraction, 0.001f)
        assertEquals(0.0, maxRank.hoursRemaining, 0.001)
    }

    @Test
    fun badges_unlockAccuratelyForEachRule() {
        val day = LocalDate.of(2026, 6, 10)
        val now = ms(day, 18, 0)

        // Fresh state: zero badges unlocked.
        val emptyStats = computeStats(AirgapData(), nowMs = now, zone = utc)
        assertEquals(10, emptyStats.badges.size)
        assertEquals(0, emptyStats.unlockedBadgeCount)

        // Single 30m afternoon session: only FIRST_FLIP unlocks.
        val afternoon = OfflineSession(1L, ms(day, 14, 0), ms(day, 14, 30), SessionSource.HARDWARE_SWITCH)
        val afterOne = computeStats(AirgapData(sessions = listOf(afternoon)), nowMs = now, zone = utc)
        val unlocked1 = afterOne.badges.filter { it.unlocked }.map { it.badge }.toSet()
        assertEquals(setOf(AirgapBadge.FIRST_FLIP), unlocked1)

        // Dawn session (06:30–07:15): unlocks EARLY_QUIET, not NIGHT_OWL.
        val dawn = OfflineSession(2L, ms(day, 6, 30), ms(day, 7, 15), SessionSource.HARDWARE_SWITCH)
        val dawnStats = computeStats(AirgapData(sessions = listOf(dawn)), nowMs = now, zone = utc)
        val dawnUnlocked = dawnStats.badges.filter { it.unlocked }.map { it.badge }.toSet()
        assertTrue(AirgapBadge.EARLY_QUIET in dawnUnlocked)
        assertFalse(AirgapBadge.NIGHT_OWL in dawnUnlocked)

        // Night session (21:30–22:45): unlocks NIGHT_OWL and ONE_HOUR, not EARLY_QUIET.
        val night = OfflineSession(3L, ms(day, 21, 30), ms(day, 22, 45), SessionSource.HARDWARE_SWITCH)
        val nightStats = computeStats(AirgapData(sessions = listOf(night)), nowMs = ms(day, 23, 0), zone = utc)
        val nightUnlocked = nightStats.badges.filter { it.unlocked }.map { it.badge }.toSet()
        assertTrue(AirgapBadge.NIGHT_OWL in nightUnlocked)
        assertTrue(AirgapBadge.ONE_HOUR in nightUnlocked)
        assertFalse(AirgapBadge.EARLY_QUIET in nightUnlocked)

        // Overnight 9h session (22:00 -> 07:00 next day): unlocks depth triad + night + dawn + first flip.
        val overnight = OfflineSession(4L, ms(day, 22, 0), ms(day.plusDays(1), 7, 0), SessionSource.HARDWARE_SWITCH)
        val overnightStats = computeStats(
            AirgapData(sessions = listOf(overnight)),
            nowMs = ms(day.plusDays(1), 10, 0),
            zone = utc,
        )
        val overnightUnlocked = overnightStats.badges.filter { it.unlocked }.map { it.badge }.toSet()
        assertTrue(AirgapBadge.FIRST_FLIP in overnightUnlocked)
        assertTrue(AirgapBadge.ONE_HOUR in overnightUnlocked)
        assertTrue(AirgapBadge.FOUR_HOURS in overnightUnlocked)
        assertTrue(AirgapBadge.EIGHT_HOURS in overnightUnlocked)
        assertTrue(AirgapBadge.NIGHT_OWL in overnightUnlocked)
        assertTrue(AirgapBadge.EARLY_QUIET in overnightUnlocked)
    }

    @Test
    fun badges_thirtyDayStreakAndCenturyUnlock() {
        val today = LocalDate.of(2026, 7, 15)
        // 30 consecutive days with 4 hours each = 120 hours total, 30-day streak at 2h goal.
        val sessions = (0 until 30).map { offset ->
            val d = today.minusDays(offset.toLong())
            OfflineSession(
                id = (offset + 1).toLong(),
                startMs = ms(d, 10, 0),
                endMs = ms(d, 14, 0),
                source = SessionSource.HARDWARE_SWITCH,
            )
        }
        val stats = computeStats(
            AirgapData(sessions = sessions, settings = AirgapSettings(dailyGoalMinutes = 120)),
            nowMs = ms(today, 18, 0),
            zone = utc,
        )

        assertEquals(30, stats.currentStreak)
        assertEquals(30, stats.bestStreak)
        assertEquals(120L * 3_600_000L, stats.totalLifetimeMs)
        assertEquals(AirgapRank.DEAD_AIR, stats.rankProgress.current)

        val unlocked = stats.badges.filter { it.unlocked }.map { it.badge }.toSet()
        assertTrue(AirgapBadge.STREAK_3 in unlocked)
        assertTrue(AirgapBadge.STREAK_7 in unlocked)
        assertTrue(AirgapBadge.STREAK_30 in unlocked)
        assertTrue(AirgapBadge.CENTURY in unlocked)
        assertEquals(7, stats.last7Days.size)
        assertEquals(30, stats.last30Days.size)
        assertEquals(today, stats.last7Days.last().date)
        assertEquals(4L * 3_600_000L, stats.sevenDayAverageMs)
        assertNotNull(stats.lastCompletedSession)
    }

    @Test
    fun formattingHelpersAndChartScale() {
        assertEquals("0m", formatDuration(0L))
        assertEquals("25s", formatDuration(25_000L))
        assertEquals("45m", formatDuration(45L * 60_000L))
        assertEquals("1h", formatDuration(60L * 60_000L))
        assertEquals("1h 24m", formatDuration(84L * 60_000L))

        assertEquals("< 1m", formatHeroDuration(15_000L))
        assertEquals("1m", formatHeroDuration(60_000L))
        assertEquals("1h 05m", formatHeroDuration(65L * 60_000L))

        assertEquals("30m", formatGoalMinutes(30))
        assertEquals("2h", formatGoalMinutes(120))
        assertEquals("1h 30m", formatGoalMinutes(90))

        assertEquals("0.0h", formatHoursCompact(0L))
        assertEquals("4.5h", formatHoursCompact((4.5 * 3_600_000L).toLong()))
        assertEquals("125h", formatHoursCompact(125L * 3_600_000L))

        assertEquals(180, chartScaleMinutes(goalMinutes = 120, maxDayMinutes = 90))
        assertEquals(300, chartScaleMinutes(goalMinutes = 120, maxDayMinutes = 240))
        assertEquals("0", formatAxisMinutes(0))
        assertEquals("30m", formatAxisMinutes(30))
        assertEquals("1.5h", formatAxisMinutes(90))
        assertEquals("2h", formatAxisMinutes(120))
    }
}
