package com.kongeskog.airgap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.text.TextMMD
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure black-and-white E-Ink bar chart for 7-day or 30-day offline history.
 *
 * - Solid black bars: days that met the daily offline goal.
 * - Outlined + hatched bars: partial days below the goal (zero grey).
 * - Dotted horizontal rule: daily offline goal threshold.
 */
@Composable
fun InkBarChart(
    days: List<DayStat>,
    dailyGoalMinutes: Int,
    modifier: Modifier = Modifier,
) {
    val maxDayMinutes = days.maxOfOrNull { it.minutes } ?: 0L
    val scaleMinutes = chartScaleMinutes(dailyGoalMinutes, maxDayMinutes)
    val measurer = rememberTextMeasurer()
    val axisLabelStyle = TextStyle(
        color = Color.Black,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
    )
    val todayLabelStyle = TextStyle(
        color = Color.Black,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
    )
    val shape = RoundedCornerShape(8.dp)
    val todayLabel = stringResource(R.string.date_today)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.White, shape)
            .border(2.dp, Color.Black, shape)
            .padding(12.dp),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = true),
        ) {
            if (days.isEmpty()) return@Canvas

            val leftAxisW = 38.dp.toPx()
            val topPad = 10.dp.toPx()
            val bottomAxisH = 26.dp.toPx()
            val rightPad = 4.dp.toPx()

            val plotLeft = leftAxisW
            val plotRight = size.width - rightPad
            val plotTop = topPad
            val plotBottom = size.height - bottomAxisH
            val plotW = (plotRight - plotLeft).coerceAtLeast(1f)
            val plotH = (plotBottom - plotTop).coerceAtLeast(1f)

            val scaleMs = scaleMinutes * 60_000f
            val goalMs = dailyGoalMinutes * 60_000f
            val goalY = plotBottom - (goalMs / scaleMs).coerceIn(0f, 1f) * plotH

            // Y-axis top tick label
            val topText = measurer.measure(formatAxisMinutes(scaleMinutes), axisLabelStyle)
            drawText(
                topText,
                topLeft = Offset(
                    x = (leftAxisW - topText.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                    y = (plotTop - topText.size.height / 2f).coerceAtLeast(0f),
                ),
            )

            // Y-axis goal tick label (only if cleanly separated from top and 0)
            val goalText = measurer.measure(formatAxisMinutes(dailyGoalMinutes), todayLabelStyle)
            val goalLabelTop = goalY - goalText.size.height / 2f
            if (goalLabelTop > topText.size.height + 2.dp.toPx() &&
                goalLabelTop + goalText.size.height < plotBottom - 12.dp.toPx()
            ) {
                drawText(
                    goalText,
                    topLeft = Offset(
                        x = (leftAxisW - goalText.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                        y = goalLabelTop,
                    ),
                )
            }

            // Y-axis 0 label
            val zeroText = measurer.measure("0", axisLabelStyle)
            drawText(
                zeroText,
                topLeft = Offset(
                    x = (leftAxisW - zeroText.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                    y = plotBottom - zeroText.size.height / 2f,
                ),
            )

            // Dotted horizontal goal line
            val dotLen = 4.dp.toPx()
            val gapLen = 4.dp.toPx()
            drawLine(
                color = Color.Black,
                start = Offset(plotLeft, goalY),
                end = Offset(plotRight, goalY),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dotLen, gapLen), 0f),
            )

            // Bars
            val count = days.size
            val slotW = plotW / count
            val barGap = if (count <= 7) 10.dp.toPx() else 2.dp.toPx()
            val barW = (slotW - barGap).coerceAtLeast(2.dp.toPx())
            val strokePx = if (count <= 7) 2.dp.toPx() else 1.5.dp.toPx()
            val hatchStep = 5.5.dp.toPx()

            days.forEachIndexed { idx, day ->
                val centerX = plotLeft + slotW * idx + slotW / 2f
                val barLeft = centerX - barW / 2f
                val frac = (day.durationMs.toFloat() / scaleMs).coerceIn(0f, 1f)
                val barH = frac * plotH

                if (day.durationMs > 0L) {
                    val effectiveH = barH.coerceAtLeast(3.dp.toPx())
                    val barTop = (plotBottom - effectiveH).coerceAtLeast(plotTop)
                    if (day.goalMet) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(barLeft, barTop),
                            size = Size(barW, plotBottom - barTop),
                        )
                    } else {
                        // White interior + diagonal black hatch + crisp black border (zero grey!)
                        val rectHeight = plotBottom - barTop
                        drawRect(
                            color = Color.White,
                            topLeft = Offset(barLeft, barTop),
                            size = Size(barW, rectHeight),
                        )
                        if (barW >= 10.dp.toPx() && rectHeight >= 6.dp.toPx()) {
                            clipRect(
                                left = barLeft,
                                top = barTop,
                                right = barLeft + barW,
                                bottom = plotBottom,
                            ) {
                                var x = barLeft - rectHeight
                                val endX = barLeft + barW + rectHeight
                                while (x < endX) {
                                    drawLine(
                                        color = Color.Black,
                                        start = Offset(x, plotBottom),
                                        end = Offset(x + rectHeight, barTop),
                                        strokeWidth = 1.25.dp.toPx(),
                                    )
                                    x += hatchStep
                                }
                            }
                        } else if (rectHeight >= 8.dp.toPx()) {
                            // Narrow 30-day partial bars: crisp horizontal rungs stay sharp on E-Ink.
                            var y = plotBottom - 4.dp.toPx()
                            while (y > barTop + 2.dp.toPx()) {
                                drawLine(
                                    color = Color.Black,
                                    start = Offset(barLeft, y),
                                    end = Offset(barLeft + barW, y),
                                    strokeWidth = 1.dp.toPx(),
                                )
                                y -= 4.dp.toPx()
                            }
                        }
                        val half = strokePx / 2f
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(barLeft + half, barTop + half),
                            size = Size(
                                (barW - strokePx).coerceAtLeast(1f),
                                (rectHeight - strokePx).coerceAtLeast(1f),
                            ),
                            style = Stroke(width = strokePx),
                        )
                    }
                }
            }

            // Solid baseline axis
            drawLine(
                color = Color.Black,
                start = Offset(plotLeft, plotBottom),
                end = Offset(plotRight, plotBottom),
                strokeWidth = 2.dp.toPx(),
            )

            // X-axis labels
            val labelY = plotBottom + 5.dp.toPx()
            if (count <= 7) {
                days.forEachIndexed { idx, day ->
                    val isLast = idx == count - 1
                    val shortDay = day.date.dayOfWeek
                        .getDisplayName(JavaTextStyle.SHORT, Locale.getDefault())
                        .take(2)
                    val measured = measurer.measure(shortDay, if (isLast) todayLabelStyle else axisLabelStyle)
                    val cx = plotLeft + slotW * idx + slotW / 2f
                    val tx = (cx - measured.size.width / 2f).coerceIn(plotLeft, plotRight - measured.size.width)
                    drawText(measured, topLeft = Offset(tx, labelY))
                    if (isLast) {
                        drawLine(
                            color = Color.Black,
                            start = Offset(tx, labelY + measured.size.height + 1.dp.toPx()),
                            end = Offset(tx + measured.size.width, labelY + measured.size.height + 1.dp.toPx()),
                            strokeWidth = 2.dp.toPx(),
                        )
                    }
                }
            } else {
                val fmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
                val tickIndices = listOf(0, count / 3, (count * 2) / 3, count - 1).distinct()
                tickIndices.forEach { idx ->
                    val isLast = idx == count - 1
                    val text = if (isLast) todayLabel else days[idx].date.format(fmt)
                    val measured = measurer.measure(text, if (isLast) todayLabelStyle else axisLabelStyle)
                    val cx = plotLeft + slotW * idx + slotW / 2f
                    val tx = when {
                        idx == 0 -> plotLeft
                        isLast -> (plotRight - measured.size.width).coerceAtLeast(plotLeft)
                        else -> (cx - measured.size.width / 2f).coerceIn(plotLeft, plotRight - measured.size.width)
                    }
                    drawText(measured, topLeft = Offset(tx, labelY))
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Crisp monochrome legend row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendItem(stringResource(R.string.chart_goal_met)) {
                Box(Modifier.size(12.dp).background(Color.Black))
            }
            LegendItem(stringResource(R.string.chart_partial)) {
                Canvas(Modifier.size(12.dp)) {
                    drawRect(Color.White)
                    drawLine(Color.Black, Offset(0f, size.height), Offset(size.width, 0f), strokeWidth = 1.5.dp.toPx())
                    drawRect(Color.Black, style = Stroke(width = 1.5.dp.toPx()))
                }
            }
            LegendItem(stringResource(R.string.chart_goal_legend, formatGoalMinutes(dailyGoalMinutes))) {
                Canvas(Modifier.width(18.dp).height(12.dp)) {
                    drawLine(
                        color = Color.Black,
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width, size.height / 2f),
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f),
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendItem(label: String, swatch: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        swatch()
        Spacer(Modifier.width(6.dp))
        TextMMD(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/**
 * Custom geometric monochrome rank emblem for the 7 Airgap tiers.
 * Pure black strokes and fills on white, crisp on E-Ink.
 */
@Composable
fun RankEmblem(
    rank: AirgapRank,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) * 0.44f
        val stroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Miter)
        val thin = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Miter)

        when (rank) {
            AirgapRank.FIRST_STATIC -> {
                drawCircle(Color.Black, radius = r, center = Offset(cx, cy), style = stroke)
                drawLine(Color.Black, Offset(cx - r * 0.55f, cy), Offset(cx - r * 0.18f, cy), strokeWidth = 2.5.dp.toPx())
                drawLine(Color.Black, Offset(cx + r * 0.18f, cy), Offset(cx + r * 0.55f, cy), strokeWidth = 2.5.dp.toPx())
                drawCircle(Color.Black, radius = r * 0.12f, center = Offset(cx, cy))
            }

            AirgapRank.QUIET_HOUR -> {
                drawCircle(Color.Black, radius = r, center = Offset(cx, cy), style = stroke)
                drawArc(
                    color = Color.Black,
                    startAngle = 90f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset(cx - r * 0.68f, cy - r * 0.68f),
                    size = Size(r * 1.36f, r * 1.36f),
                )
                drawCircle(Color.Black, radius = r * 0.68f, center = Offset(cx, cy), style = thin)
            }

            AirgapRank.SIGNAL_DRIFT -> {
                drawArc(
                    color = Color.Black,
                    startAngle = -60f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2f, r * 2f),
                    style = stroke,
                )
                drawArc(
                    color = Color.Black,
                    startAngle = 120f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2f, r * 2f),
                    style = stroke,
                )
                drawCircle(Color.Black, radius = r * 0.48f, center = Offset(cx, cy), style = stroke)
                drawCircle(Color.Black, radius = r * 0.18f, center = Offset(cx, cy))
            }

            AirgapRank.RADIO_SILENCE -> {
                drawCircle(Color.Black, radius = r, center = Offset(cx, cy), style = stroke)
                drawCircle(Color.Black, radius = r * 0.55f, center = Offset(cx, cy), style = thin)
                drawCircle(Color.Black, radius = r * 0.16f, center = Offset(cx, cy))
                // Bold diagonal silence slash
                drawLine(
                    color = Color.White,
                    start = Offset(cx - r * 0.72f, cy + r * 0.72f),
                    end = Offset(cx + r * 0.72f, cy - r * 0.72f),
                    strokeWidth = 6.dp.toPx(),
                )
                drawLine(
                    color = Color.Black,
                    start = Offset(cx - r * 0.72f, cy + r * 0.72f),
                    end = Offset(cx + r * 0.72f, cy - r * 0.72f),
                    strokeWidth = 2.75.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            AirgapRank.DEAD_AIR -> {
                drawRect(
                    color = Color.Black,
                    topLeft = Offset(cx - r * 0.88f, cy - r * 0.88f),
                    size = Size(r * 1.76f, r * 1.76f),
                    style = stroke,
                )
                val diamond = polygonPath(cx, cy, r * 0.62f, sides = 4, startAngleDeg = -90f)
                drawPath(diamond, Color.Black)
                drawCircle(Color.White, radius = r * 0.18f, center = Offset(cx, cy))
            }

            AirgapRank.FARADAY -> {
                val hex = polygonPath(cx, cy, r, sides = 6, startAngleDeg = -90f)
                val innerHex = polygonPath(cx, cy, r * 0.58f, sides = 6, startAngleDeg = -90f)
                drawPath(hex, Color.Black, style = stroke)
                drawPath(innerHex, Color.Black, style = thin)
                // Faraday cage bars
                drawLine(Color.Black, Offset(cx - r * 0.5f, cy), Offset(cx + r * 0.5f, cy), strokeWidth = 2.dp.toPx())
                drawLine(Color.Black, Offset(cx, cy - r * 0.52f), Offset(cx, cy + r * 0.52f), strokeWidth = 2.dp.toPx())
            }

            AirgapRank.OFF_GRID_GHOST -> {
                val octOuter = polygonPath(cx, cy, r, sides = 8, startAngleDeg = -67.5f)
                val octInner = polygonPath(cx, cy, r * 0.72f, sides = 8, startAngleDeg = -67.5f)
                val core = polygonPath(cx, cy, r * 0.40f, sides = 4, startAngleDeg = -90f)
                drawPath(octOuter, Color.Black, style = stroke)
                drawPath(octInner, Color.Black, style = thin)
                drawPath(core, Color.Black)
                drawCircle(Color.White, radius = r * 0.12f, center = Offset(cx, cy))
            }
        }
    }
}

/** Crisp monochrome geometric seal icon for each milestone badge. */
@Composable
fun BadgeSealIcon(
    badge: AirgapBadge,
    unlocked: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) * 0.42f
        val strokeW = if (unlocked) 2.2.dp.toPx() else 1.5.dp.toPx()
        val stroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (badge) {
            AirgapBadge.FIRST_FLIP -> {
                drawRoundRect(
                    color = Color.Black,
                    topLeft = Offset(cx - r, cy - r * 0.58f),
                    size = Size(r * 2f, r * 1.16f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r * 0.58f),
                    style = stroke,
                )
                drawCircle(
                    color = Color.Black,
                    radius = r * 0.34f,
                    center = Offset(cx + r * 0.40f, cy),
                    style = if (unlocked) androidx.compose.ui.graphics.drawscope.Fill else stroke,
                )
            }

            AirgapBadge.ONE_HOUR, AirgapBadge.FOUR_HOURS, AirgapBadge.EIGHT_HOURS -> {
                drawCircle(Color.Black, radius = r, center = Offset(cx, cy), style = stroke)
                val sweep = when (badge) {
                    AirgapBadge.ONE_HOUR -> 90f
                    AirgapBadge.FOUR_HOURS -> 180f
                    else -> 270f
                }
                if (unlocked) {
                    drawArc(
                        color = Color.Black,
                        startAngle = -90f,
                        sweepAngle = sweep,
                        useCenter = true,
                        topLeft = Offset(cx - r * 0.72f, cy - r * 0.72f),
                        size = Size(r * 1.44f, r * 1.44f),
                    )
                } else {
                    drawLine(Color.Black, Offset(cx, cy), Offset(cx, cy - r * 0.6f), strokeWidth = strokeW)
                    drawLine(Color.Black, Offset(cx, cy), Offset(cx + r * 0.45f, cy), strokeWidth = strokeW)
                }
            }

            AirgapBadge.STREAK_3, AirgapBadge.STREAK_7, AirgapBadge.STREAK_30 -> {
                val count = when (badge) {
                    AirgapBadge.STREAK_3 -> 3
                    AirgapBadge.STREAK_7 -> 4
                    else -> 5
                }
                val gap = (r * 2f) / count
                for (i in 0 until count) {
                    val x = cx - r + gap * i + gap * 0.5f
                    val barH = r * (0.6f + 0.35f * (i.toFloat() / (count - 1).coerceAtLeast(1)))
                    drawLine(
                        color = Color.Black,
                        start = Offset(x, cy + r * 0.75f),
                        end = Offset(x, cy + r * 0.75f - barH * 1.4f),
                        strokeWidth = if (unlocked) 2.5.dp.toPx() else 1.5.dp.toPx(),
                        cap = StrokeCap.Square,
                    )
                }
            }

            AirgapBadge.EARLY_QUIET -> {
                // Rising sun over horizon
                drawLine(Color.Black, Offset(cx - r, cy + r * 0.35f), Offset(cx + r, cy + r * 0.35f), strokeWidth = strokeW)
                drawArc(
                    color = Color.Black,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = unlocked,
                    topLeft = Offset(cx - r * 0.58f, cy - r * 0.23f),
                    size = Size(r * 1.16f, r * 1.16f),
                    style = if (unlocked) androidx.compose.ui.graphics.drawscope.Fill else stroke,
                )
                drawLine(Color.Black, Offset(cx, cy - r * 0.85f), Offset(cx, cy - r * 0.45f), strokeWidth = strokeW)
            }

            AirgapBadge.NIGHT_OWL -> {
                // Crisp crescent moon (filled when unlocked, clean double-arc outline when locked)
                val outerCenter = Offset(cx - r * 0.08f, cy)
                val outerRadius = r * 0.82f
                val cutCenter = Offset(cx + r * 0.30f, cy - r * 0.16f)
                val cutRadius = r * 0.62f
                if (unlocked) {
                    drawCircle(Color.Black, radius = outerRadius, center = outerCenter)
                    drawCircle(Color.White, radius = cutRadius, center = cutCenter)
                } else {
                    val outerClip = Path().apply {
                        addOval(
                            androidx.compose.ui.geometry.Rect(
                                outerCenter.x - outerRadius,
                                outerCenter.y - outerRadius,
                                outerCenter.x + outerRadius,
                                outerCenter.y + outerRadius,
                            ),
                        )
                    }
                    drawCircle(Color.Black, radius = outerRadius, center = outerCenter, style = stroke)
                    drawCircle(Color.White, radius = cutRadius, center = cutCenter)
                    clipPath(outerClip) {
                        drawCircle(Color.Black, radius = cutRadius, center = cutCenter, style = stroke)
                    }
                }
            }

            AirgapBadge.CENTURY -> {
                val hex = polygonPath(cx, cy, r, sides = 6, startAngleDeg = -90f)
                drawPath(hex, Color.Black, style = stroke)
                val inner = polygonPath(cx, cy, r * 0.48f, sides = 4, startAngleDeg = -90f)
                if (unlocked) {
                    drawPath(inner, Color.Black)
                } else {
                    drawPath(inner, Color.Black, style = stroke)
                }
            }
        }
    }
}

private fun DrawScope.polygonPath(
    cx: Float,
    cy: Float,
    radius: Float,
    sides: Int,
    startAngleDeg: Float,
): Path {
    val path = Path()
    for (i in 0 until sides) {
        val rad = ((startAngleDeg + 360f * i / sides) * PI / 180.0)
        val x = cx + (radius * cos(rad)).toFloat()
        val y = cy + (radius * sin(rad)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}
