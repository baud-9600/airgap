package com.kongeskog.airgap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.divider.HorizontalDividerMMD
import com.mudita.mmd.components.progress_indicator.LinearProgressIndicatorMMD
import com.mudita.mmd.components.text.TextMMD

@Composable
fun RanksScreen(
    data: AirgapData,
    stats: AirgapStatsSnapshot,
    onSelectGoalMinutes: (Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val rp = stats.rankProgress
    val badgeRows = stats.badges.chunked(2)
    val cardShape = RoundedCornerShape(8.dp)

    ScrollList(Modifier.fillMaxSize(), state = listState) {
        item("rank_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Gutter, vertical = 12.dp)
                    .background(Color.White, cardShape)
                    .border(3.dp, Color.Black, cardShape)
                    .padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RankEmblem(
                        rank = rp.current,
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        TextMMD(
                            text = stringResource(R.string.rank_position, rp.current.level, AirgapRank.entries.size),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        TextMMD(
                            text = stringResource(rp.current.titleRes),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextMMD(
                            text = stringResource(rp.current.taglineRes),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                LinearProgressIndicatorMMD(
                    progress = { rp.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp),
                )

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextMMD(
                        text = stringResource(R.string.ranks_total, formatHoursCompact(stats.totalLifetimeMs)),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    TextMMD(
                        text = if (rp.next != null) {
                            stringResource(
                                R.string.ranks_to_next,
                                formatHoursRemaining(rp.hoursRemaining),
                                stringResource(rp.next.titleRes),
                            )
                        } else {
                            stringResource(R.string.ranks_max)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        item("milestones_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Gutter, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextMMD(
                    text = stringResource(R.string.milestones),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                TextMMD(
                    text = "${stats.unlockedBadgeCount} / ${stats.badges.size}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        items(badgeRows, key = { row -> row.first().badge.name }) { pair ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Gutter, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { status ->
                    BadgeCard(
                        status = status,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        item("goal_section") {
            Spacer(Modifier.height(12.dp))
            HorizontalDividerMMD(thickness = 2.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Gutter, vertical = 14.dp),
            ) {
                TextMMD(
                    text = stringResource(R.string.daily_goal_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(10.dp))
                GOAL_PRESETS_MINUTES.chunked(3).forEachIndexed { rowIdx, presets ->
                    if (rowIdx > 0) Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        presets.forEach { mins ->
                            ChoiceButton(
                                text = formatGoalMinutes(mins),
                                selected = data.settings.dailyGoalMinutes == mins,
                                modifier = Modifier.weight(1f),
                            ) { onSelectGoalMinutes(mins) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgeCard(
    status: BadgeStatus,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    val borderMod = if (status.unlocked) {
        Modifier.border(3.dp, Color.Black, shape)
    } else {
        Modifier.dottedBorder(strokeWidth = 1.5.dp, color = Color.Black, cornerRadius = 8.dp)
    }

    Column(
        modifier = modifier
            .height(138.dp)
            .background(Color.White, shape)
            .then(borderMod)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BadgeSealIcon(
                badge = status.badge,
                unlocked = status.unlocked,
                modifier = Modifier.size(28.dp),
            )
            if (status.unlocked) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(Color.Black, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = stringResource(R.string.badge_unlocked),
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                }
            } else {
                Canvas(Modifier.size(20.dp)) {
                    drawCircle(
                        color = Color.Black,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            }
        }

        Column {
            TextMMD(
                text = stringResource(status.badge.titleRes),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            TextMMD(
                text = stringResource(status.badge.requirementRes),
                style = MaterialTheme.typography.labelSmall,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
