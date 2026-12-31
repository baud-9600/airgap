package com.kongeskog.airgap

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.mudita.mmd.components.divider.HorizontalDividerMMD
import com.mudita.mmd.components.text.TextMMD
import java.time.ZoneId

@Composable
fun HistoryScreen(
    data: AirgapData,
    stats: AirgapStatsSnapshot,
    nowMs: Long,
    onOpenSessions: () -> Unit,
) {
    var rangeDays by rememberSaveable { mutableIntStateOf(7) }

    val series = if (rangeDays == 7) stats.last7Days else stats.last30Days
    val periodAvgMs = if (rangeDays == 7) stats.sevenDayAverageMs else stats.thirtyDayAverageMs
    val periodBestMs = if (rangeDays == 7) stats.sevenDayBestMs else stats.thirtyDayBestMs
    val completedCount = remember(data.sessions) { data.sessions.count { !it.isActive } }
    val active = stats.activeSession
    val cardShape = RoundedCornerShape(8.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Gutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Range toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceButton(
                text = stringResource(R.string.range_7_days),
                selected = rangeDays == 7,
                modifier = Modifier.weight(1f),
            ) { rangeDays = 7 }
            ChoiceButton(
                text = stringResource(R.string.range_30_days),
                selected = rangeDays == 30,
                modifier = Modifier.weight(1f),
            ) { rangeDays = 30 }
        }

        // Full-width ink bar chart fills the remaining height cleanly with zero scrolling.
        InkBarChart(
            days = series,
            dailyGoalMinutes = data.settings.dailyGoalMinutes,
            modifier = Modifier.weight(1f),
        )

        // Period summary row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatTile(
                value = formatDuration(periodAvgMs),
                label = stringResource(R.string.stat_avg_day),
                modifier = Modifier.weight(1f),
            )
            StatTile(
                value = formatDuration(periodBestMs),
                label = stringResource(R.string.stat_best_day),
                modifier = Modifier.weight(1f),
            )
            StatTile(
                value = formatDuration(stats.longestSessionMs),
                label = stringResource(R.string.stat_longest),
                modifier = Modifier.weight(1f),
            )
        }

        // Sessions entry card -> opens full scrollable session log when tapped
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(Color.White, cardShape)
                .border(2.dp, Color.Black, cardShape)
                .clickable(onClick = onOpenSessions)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextMMD(
                text = stringResource(R.string.sessions_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            val summary = when {
                active != null -> stringResource(R.string.history_live, formatHeroDuration(active.durationMs(nowMs)))
                completedCount == 0 -> stringResource(R.string.history_none_yet)
                completedCount == 1 -> stringResource(R.string.history_one_logged)
                else -> stringResource(R.string.history_n_logged, completedCount)
            }
            TextMMD(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = stringResource(R.string.history_view_sessions),
                tint = Color.Black,
            )
        }
    }
}

@Composable
fun SessionsScreen(
    data: AirgapData,
    stats: AirgapStatsSnapshot,
    nowMs: Long,
    onDeleteSession: (Long) -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val context = LocalContext.current
    val h24 = is24Hour(context)
    val zone = ZoneId.systemDefault()
    var pendingDelete by remember { mutableStateOf<OfflineSession?>(null) }

    val completedSessions = remember(data.sessions) {
        data.sessions.filter { !it.isActive }.sortedByDescending { it.startMs }
    }
    val active = stats.activeSession

    ScrollList(Modifier.fillMaxSize(), state = listState) {
        if (active != null) {
            item("active_session") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .padding(horizontal = Gutter, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TagChip(stringResource(R.string.sessions_tag_live), filled = true)
                            Spacer(Modifier.width(8.dp))
                            TextMMD(
                                text = formatHeroDuration(active.durationMs(nowMs)),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TextMMD(
                            text = formatTimeRange(context, active.startMs, null, stats.today, h24, zone),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDividerMMD(thickness = 2.dp)
            }
        }

        if (completedSessions.isEmpty() && active == null) {
            item("empty_history") {
                TextMMD(
                    text = stringResource(R.string.sessions_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 24.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Gutter, vertical = 32.dp),
                )
            }
        }

        items(completedSessions, key = { it.id }) { session ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp)
                    .padding(start = Gutter, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    TextMMD(
                        text = formatDuration(session.durationMs(nowMs)),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    TextMMD(
                        text = formatTimeRange(context, session.startMs, session.endMs, stats.today, h24, zone),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { pendingDelete = session }) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.sessions_delete_desc),
                        tint = Color.Black,
                    )
                }
            }
            HorizontalDividerMMD(thickness = 2.dp)
        }
    }

    pendingDelete?.let { session ->
        EinkDialog(
            title = stringResource(R.string.sessions_delete_title),
            onDismiss = { pendingDelete = null },
            primaryLabel = stringResource(R.string.action_delete),
            onPrimary = {
                onDeleteSession(session.id)
                pendingDelete = null
            },
            secondaryLabel = stringResource(R.string.action_cancel),
            onSecondary = { pendingDelete = null },
        ) {
            TextMMD(
                text = formatDuration(session.durationMs(nowMs)),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            TextMMD(
                text = formatTimeRange(context, session.startMs, session.endMs, stats.today, h24, zone),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
