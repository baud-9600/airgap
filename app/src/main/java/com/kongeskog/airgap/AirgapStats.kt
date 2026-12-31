package com.kongeskog.airgap

import androidx.annotation.StringRes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ceil

enum class AirgapRank(
    val level: Int,
    @StringRes val titleRes: Int,
    val requiredHours: Int,
    @StringRes val taglineRes: Int,
) {
    FIRST_STATIC(1, R.string.rank_first_static_title, 0, R.string.rank_first_static_tagline),
    QUIET_HOUR(2, R.string.rank_quiet_hour_title, 5, R.string.rank_quiet_hour_tagline),
    SIGNAL_DRIFT(3, R.string.rank_signal_drift_title, 15, R.string.rank_signal_drift_tagline),
    RADIO_SILENCE(4, R.string.rank_radio_silence_title, 40, R.string.rank_radio_silence_tagline),
    DEAD_AIR(5, R.string.rank_dead_air_title, 100, R.string.rank_dead_air_tagline),
    FARADAY(6, R.string.rank_faraday_title, 250, R.string.rank_faraday_tagline),
    OFF_GRID_GHOST(7, R.string.rank_off_grid_ghost_title, 500, R.string.rank_off_grid_ghost_tagline),
}

data class RankProgress(
    val current: AirgapRank,
    val next: AirgapRank?,
    val totalHours: Double,
    val hoursRemaining: Double,
    val fraction: Float,
)

enum class AirgapBadge(
    @StringRes val titleRes: Int,
    @StringRes val requirementRes: Int,
) {
    FIRST_FLIP(R.string.badge_first_flip_title, R.string.badge_first_flip_requirement),
    ONE_HOUR(R.string.badge_one_hour_title, R.string.badge_one_hour_requirement),
    FOUR_HOURS(R.string.badge_four_hours_title, R.string.badge_four_hours_requirement),
    EIGHT_HOURS(R.string.badge_eight_hours_title, R.string.badge_eight_hours_requirement),
    STREAK_3(R.string.badge_streak_3_title, R.string.badge_streak_3_requirement),
    STREAK_7(R.string.badge_streak_7_title, R.string.badge_streak_7_requirement),
    STREAK_30(R.string.badge_streak_30_title, R.string.badge_streak_30_requirement),
    EARLY_QUIET(R.string.badge_early_quiet_title, R.string.badge_early_quiet_requirement),
    NIGHT_OWL(R.string.badge_night_owl_title, R.string.badge_night_owl_requirement),
    CENTURY(R.string.badge_century_title, R.string.badge_century_requirement),
}

data class BadgeStatus(
    val badge: AirgapBadge,
    val unlocked: Boolean,
)

data class DayStat(
    val date: LocalDate,
    val durationMs: Long,
    val goalMs: Long,
) {
    val minutes: Long get() = durationMs / 60_000L
    val goalMet: Boolean get() = goalMs > 0L && durationMs >= goalMs
    val progress: Float get() = if (goalMs <= 0L) 1f else (durationMs.toFloat() / goalMs.toFloat()).coerceIn(0f, 1f)
}

data class StreakInfo(
    val current: Int,
    val best: Int,
)

data class AirgapStatsSnapshot(
    val today: LocalDate,
    val todayMs: Long,
    val dailyGoalMs: Long,
    val todayProgress: Float,
    val todayGoalMet: Boolean,
    val currentStreak: Int,
    val bestStreak: Int,
    val sevenDayAverageMs: Long,
    val sevenDayBestMs: Long,
    val thirtyDayAverageMs: Long,
    val thirtyDayBestMs: Long,
    val totalLifetimeMs: Long,
    val longestSessionMs: Long,
    val completedSessionCount: Int,
    val rankProgress: RankProgress,
    val badges: List<BadgeStatus>,
    val unlockedBadgeCount: Int,
    val activeSession: OfflineSession?,
    val lastCompletedSession: OfflineSession?,
    val last7Days: List<DayStat>,
    val last30Days: List<DayStat>,
)

/**
 * Splits every session accurately across local midnight boundaries using [zone], returning total
 * offline milliseconds keyed by calendar [LocalDate]. Handles multi-day sessions and DST changes.
 */
fun dailyTotalsMs(
    sessions: List<OfflineSession>,
    nowMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): Map<LocalDate, Long> {
    val totals = LinkedHashMap<LocalDate, Long>()
    for (session in sessions) {
        val start = session.startMs
        val end = session.endMs ?: nowMs
        if (end <= start) continue

        var date = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        var cursor = start
        while (cursor < end) {
            val nextMidnight = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val segmentEnd = minOf(end, nextMidnight)
            if (segmentEnd > cursor) {
                totals[date] = (totals[date] ?: 0L) + (segmentEnd - cursor)
            }
            if (nextMidnight <= cursor) break
            cursor = nextMidnight
            date = date.plusDays(1)
        }
    }
    return totals
}

/** Convenience wrapper returning floor whole minutes per local date. */
fun dailyTotalsMinutes(
    sessions: List<OfflineSession>,
    nowMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): Map<LocalDate, Long> = dailyTotalsMs(sessions, nowMs, zone).mapValues { it.value / 60_000L }

/** Builds a chronological list of [days] day buckets ending on [today]. */
fun buildDailySeries(
    dailyTotals: Map<LocalDate, Long>,
    today: LocalDate,
    days: Int,
    dailyGoalMinutes: Int,
): List<DayStat> {
    if (days <= 0) return emptyList()
    val goalMs = dailyGoalMinutes.coerceAtLeast(1) * 60_000L
    val startDate = today.minusDays((days - 1).toLong())
    return List(days) { offset ->
        val d = startDate.plusDays(offset.toLong())
        DayStat(date = d, durationMs = dailyTotals[d] ?: 0L, goalMs = goalMs)
    }
}

/**
 * Computes current and best consecutive goal streaks up to [today].
 *
 * Current streak stays alive if yesterday met the goal while today is still in progress; if today
 * has already met the goal, today is included in the count.
 */
fun computeStreaks(
    dailyTotals: Map<LocalDate, Long>,
    today: LocalDate,
    dailyGoalMinutes: Int,
): StreakInfo {
    val goalMs = dailyGoalMinutes.coerceAtLeast(1) * 60_000L
    val metDates = dailyTotals.entries
        .filter { (date, ms) -> !date.isAfter(today) && ms >= goalMs }
        .map { it.key }
        .toHashSet()

    if (metDates.isEmpty()) return StreakInfo(current = 0, best = 0)

    // Current streak: start from today if met, otherwise yesterday if met.
    var current = 0
    var cursor = when {
        today in metDates -> today
        today.minusDays(1) in metDates -> today.minusDays(1)
        else -> null
    }
    while (cursor != null && cursor in metDates) {
        current++
        cursor = cursor.minusDays(1)
    }

    // Best streak across all historical dates <= today.
    val sorted = metDates.sorted()
    var best = 0
    var run = 0
    var prev: LocalDate? = null
    for (date in sorted) {
        run = if (prev != null && prev.plusDays(1) == date) run + 1 else 1
        if (run > best) best = run
        prev = date
    }

    return StreakInfo(current = current, best = maxOf(best, current))
}

fun computeRankProgress(totalLifetimeMs: Long): RankProgress {
    val totalHours = totalLifetimeMs.coerceAtLeast(0L) / 3_600_000.0
    val current = AirgapRank.entries.last { totalHours >= it.requiredHours }
    val next = AirgapRank.entries.getOrNull(current.ordinal + 1)
    if (next == null) {
        return RankProgress(
            current = current,
            next = null,
            totalHours = totalHours,
            hoursRemaining = 0.0,
            fraction = 1f,
        )
    }
    val span = (next.requiredHours - current.requiredHours).toDouble()
    val fraction = ((totalHours - current.requiredHours) / span).toFloat().coerceIn(0f, 1f)
    val remaining = (next.requiredHours - totalHours).coerceAtLeast(0.0)
    return RankProgress(
        current = current,
        next = next,
        totalHours = totalHours,
        hoursRemaining = remaining,
        fraction = fraction,
    )
}

/**
 * Returns true if the interval [startMs, endMs) overlaps the local-time hour window
 * `[startHour:00, endHour:00)` on any calendar day it spans.
 * Supports `endHour == 24` for end-of-day midnight.
 */
fun intervalOverlapsLocalHours(
    startMs: Long,
    endMs: Long,
    zone: ZoneId,
    startHour: Int,
    endHour: Int,
): Boolean {
    if (endMs <= startMs) return false
    var date = Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate()
    val endDate = Instant.ofEpochMilli(endMs - 1L).atZone(zone).toLocalDate()
    var guard = 0
    while (!date.isAfter(endDate) && guard < 4000) {
        val winStart = date.atTime(startHour, 0).atZone(zone).toInstant().toEpochMilli()
        val winEnd = if (endHour >= 24) {
            date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        } else {
            date.atTime(endHour, 0).atZone(zone).toInstant().toEpochMilli()
        }
        if (maxOf(startMs, winStart) < minOf(endMs, winEnd)) return true
        date = date.plusDays(1)
        guard++
    }
    return false
}

fun evaluateBadges(
    sessions: List<OfflineSession>,
    nowMs: Long,
    minSessionSeconds: Int,
    bestStreak: Int,
    totalLifetimeMs: Long,
    longestSessionMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<BadgeStatus> {
    val minQualifyingMs = minSessionSeconds.coerceAtLeast(0) * 1000L
    val completedCount = sessions.count { !it.isActive }
    val qualifyingSessions = sessions.filter { !it.isActive || it.durationMs(nowMs) >= minQualifyingMs }

    val hasEarlyQuiet = qualifyingSessions.any { s ->
        val end = s.endMs ?: nowMs
        intervalOverlapsLocalHours(s.startMs, end, zone, startHour = 4, endHour = 8)
    }
    val hasNightSanctuary = qualifyingSessions.any { s ->
        val end = s.endMs ?: nowMs
        intervalOverlapsLocalHours(s.startMs, end, zone, startHour = 21, endHour = 24) ||
            intervalOverlapsLocalHours(s.startMs, end, zone, startHour = 0, endHour = 4)
    }

    return AirgapBadge.entries.map { badge ->
        val unlocked = when (badge) {
            AirgapBadge.FIRST_FLIP -> completedCount >= 1
            AirgapBadge.ONE_HOUR -> longestSessionMs >= 1L * 3_600_000L
            AirgapBadge.FOUR_HOURS -> longestSessionMs >= 4L * 3_600_000L
            AirgapBadge.EIGHT_HOURS -> longestSessionMs >= 8L * 3_600_000L
            AirgapBadge.STREAK_3 -> bestStreak >= 3
            AirgapBadge.STREAK_7 -> bestStreak >= 7
            AirgapBadge.STREAK_30 -> bestStreak >= 30
            AirgapBadge.EARLY_QUIET -> hasEarlyQuiet
            AirgapBadge.NIGHT_OWL -> hasNightSanctuary
            AirgapBadge.CENTURY -> totalLifetimeMs >= 100L * 3_600_000L
        }
        BadgeStatus(badge = badge, unlocked = unlocked)
    }
}

fun computeStats(
    data: AirgapData,
    nowMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): AirgapStatsSnapshot {
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val goalMinutes = data.settings.dailyGoalMinutes.coerceAtLeast(1)
    val goalMs = goalMinutes * 60_000L

    val totals = dailyTotalsMs(data.sessions, nowMs, zone)
    val todayMs = totals[today] ?: 0L
    val todayProgress = (todayMs.toFloat() / goalMs.toFloat()).coerceIn(0f, 1f)
    val todayGoalMet = todayMs >= goalMs

    val streaks = computeStreaks(totals, today, goalMinutes)
    val last7 = buildDailySeries(totals, today, 7, goalMinutes)
    val last30 = buildDailySeries(totals, today, 30, goalMinutes)

    val sevenDayAvg = if (last7.isEmpty()) 0L else last7.sumOf { it.durationMs } / last7.size
    val sevenDayBest = last7.maxOfOrNull { it.durationMs } ?: 0L
    val thirtyDayAvg = if (last30.isEmpty()) 0L else last30.sumOf { it.durationMs } / last30.size
    val thirtyDayBest = last30.maxOfOrNull { it.durationMs } ?: 0L

    val totalLifetimeMs = data.sessions.sumOf { it.durationMs(nowMs) }
    val longestSessionMs = data.sessions.maxOfOrNull { it.durationMs(nowMs) } ?: 0L
    val completedSessions = data.sessions.filter { !it.isActive }
    val lastCompleted = completedSessions.maxByOrNull { it.endMs ?: it.startMs }

    val rankProgress = computeRankProgress(totalLifetimeMs)
    val badges = evaluateBadges(
        sessions = data.sessions,
        nowMs = nowMs,
        minSessionSeconds = data.settings.minSessionSeconds,
        bestStreak = streaks.best,
        totalLifetimeMs = totalLifetimeMs,
        longestSessionMs = longestSessionMs,
        zone = zone,
    )

    return AirgapStatsSnapshot(
        today = today,
        todayMs = todayMs,
        dailyGoalMs = goalMs,
        todayProgress = todayProgress,
        todayGoalMet = todayGoalMet,
        currentStreak = streaks.current,
        bestStreak = streaks.best,
        sevenDayAverageMs = sevenDayAvg,
        sevenDayBestMs = sevenDayBest,
        thirtyDayAverageMs = thirtyDayAvg,
        thirtyDayBestMs = thirtyDayBest,
        totalLifetimeMs = totalLifetimeMs,
        longestSessionMs = longestSessionMs,
        completedSessionCount = completedSessions.size,
        rankProgress = rankProgress,
        badges = badges,
        unlockedBadgeCount = badges.count { it.unlocked },
        activeSession = data.activeSession,
        lastCompletedSession = lastCompleted,
        last7Days = last7,
        last30Days = last30,
    )
}

/* ---- Formatting helpers (pure Kotlin) -------------------------------------- */

/** Formats a duration cleanly for lists and summaries (e.g. "0m", "25s", "45m", "1h 24m"). */
fun formatDuration(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    if (safe in 1L..59_999L) return "${safe / 1000L}s"
    val totalMinutes = safe / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
        hours > 0L -> "${hours}h"
        else -> "${minutes}m"
    }
}

/**
 * Formats the active hero counter with minute granularity so E-Ink only redraws once a minute.
 * Shows "< 1m" during the first minute, then "1m", "59m", "1h 00m", "2h 15m".
 */
fun formatHeroDuration(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    if (safe < 60_000L) return "< 1m"
    val totalMinutes = safe / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%dh %02dm", hours, minutes)
    } else {
        "${minutes}m"
    }
}

/** Formats a goal minute preset (e.g. 30 -> "30m", 60 -> "1h", 120 -> "2h"). */
fun formatGoalMinutes(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    val h = safe / 60
    val m = safe % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

/** Compact lifetime hours string for small stat boxes ("0.0h", "4.5h", "124h"). */
fun formatHoursCompact(ms: Long): String {
    val hours = ms.coerceAtLeast(0L) / 3_600_000.0
    return when {
        hours >= 100.0 -> String.format(Locale.US, "%.0fh", hours)
        else -> String.format(Locale.US, "%.1fh", hours)
    }
}

/** Hours remaining string ("4.5h", "0.2h", "120h"). */
fun formatHoursRemaining(hours: Double): String {
    val safe = hours.coerceAtLeast(0.0)
    return when {
        safe >= 100.0 -> String.format(Locale.US, "%.0fh", safe)
        safe < 0.1 && safe > 0.0 -> "< 0.1h"
        else -> String.format(Locale.US, "%.1fh", safe)
    }
}

/** Compact Y-axis label (<= 4 chars) so ticks always fit cleanly in the chart gutter. */
fun formatAxisMinutes(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    return when {
        safe == 0 -> "0"
        safe < 60 -> "${safe}m"
        safe % 60 == 0 -> "${safe / 60}h"
        else -> String.format(Locale.US, "%.1fh", safe / 60.0)
    }
}

/** Chooses a clean top Y-axis bound in minutes for the monochrome bar chart. */
fun chartScaleMinutes(goalMinutes: Int, maxDayMinutes: Long): Int {
    val goalCap = ceil(goalMinutes * 1.25).toInt()
    val dataCap = ceil(maxDayMinutes * 1.15).toInt()
    val raw = maxOf(goalCap, dataCap, 60)
    val step = when {
        raw <= 120 -> 30
        raw <= 480 -> 60
        else -> 120
    }
    return ((raw + step - 1) / step) * step
}
