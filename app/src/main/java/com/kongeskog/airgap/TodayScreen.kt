package com.kongeskog.airgap

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.progress_indicator.LinearProgressIndicatorMMD
import com.mudita.mmd.components.text.TextMMD
import java.time.ZoneId

@Composable
fun TodayScreen(
    data: AirgapData,
    stats: AirgapStatsSnapshot,
    nowMs: Long,
) {
    val context = LocalContext.current
    val h24 = is24Hour(context)
    val zone = ZoneId.systemDefault()
    val active = stats.activeSession
    val isOffline = active != null
    val heroShape = RoundedCornerShape(8.dp)
    val cardShape = RoundedCornerShape(8.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Gutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Hero status card expands to fill available height cleanly with zero scrolling.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color.White, heroShape)
                .border(3.dp, Color.Black, heroShape)
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TagChip(
                    text = if (isOffline) stringResource(R.string.status_airgapped) else stringResource(R.string.status_connected),
                    filled = isOffline,
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (active != null) {
                    val elapsedMs = active.durationMs(nowMs)
                    FixedDigits(
                        text = formatHeroDuration(elapsedMs),
                        size = 46.sp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    TextMMD(
                        text = stringResource(R.string.today_since, formatClockTime(context, active.startMs, h24, zone)),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                } else {
                    TextMMD(
                        text = stringResource(R.string.today_begin_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        lineHeight = 26.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }

        // Daily offline goal progress
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White, cardShape)
                .border(2.dp, Color.Black, cardShape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextMMD(
                    text = stringResource(R.string.today_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                TextMMD(
                    text = "${formatDuration(stats.todayMs)} / ${formatGoalMinutes(data.settings.dailyGoalMinutes)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicatorMMD(
                progress = { stats.todayProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp),
            )
            Spacer(Modifier.height(6.dp))
            if (stats.todayGoalMet) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = Color.Black,
                    )
                    Spacer(Modifier.width(6.dp))
                    TextMMD(
                        text = stringResource(R.string.today_goal_met),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                val remaining = (stats.dailyGoalMs - stats.todayMs).coerceAtLeast(0L)
                TextMMD(
                    text = stringResource(R.string.today_remaining, formatDuration(remaining)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // 3-stat summary strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatTile(
                value = stringResource(R.string.today_streak_value, stats.currentStreak),
                label = stringResource(R.string.stat_streak),
                modifier = Modifier.weight(1f),
            )
            StatTile(
                value = stringResource(R.string.today_rank_value, stats.rankProgress.current.level),
                label = stringResource(R.string.stat_rank),
                modifier = Modifier.weight(1f),
            )
            StatTile(
                value = formatHoursCompact(stats.totalLifetimeMs),
                label = stringResource(R.string.stat_lifetime),
                modifier = Modifier.weight(1f),
            )
        }

        // Calm last-session summary card when connected and a session exists
        if (!isOffline && stats.lastCompletedSession != null) {
            val last = stats.lastCompletedSession
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White, cardShape)
                    .border(2.dp, Color.Black, cardShape)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextMMD(
                        text = stringResource(R.string.today_last_session),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    TextMMD(
                        text = formatDuration(last.durationMs(nowMs)),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(2.dp))
                TextMMD(
                    text = formatTimeRange(context, last.startMs, last.endMs, stats.today, h24, zone),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
