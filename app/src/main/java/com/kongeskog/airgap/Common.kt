package com.kongeskog.airgap

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.top_app_bar.TopAppBarMMD
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val Gutter = 16.dp

/** False while the app is in the background, so nothing redraws off-screen. */
val LocalResumed = compositionLocalOf { true }

fun nowMs(): Long = System.currentTimeMillis()

/**
 * Current epoch time refreshed only on an explicit schedule when resumed.
 * Stops ticking immediately when the activity pauses so E-Ink never redraws off-screen.
 */
@Composable
fun rememberNow(active: Boolean, vararg keys: Any?, nextDelay: (Long) -> Long): State<Long> {
    val resumed = LocalResumed.current
    return produceState(nowMs(), active, resumed, *keys) {
        value = nowMs()
        if (!active || !resumed) return@produceState
        while (true) {
            delay(nextDelay(nowMs()).coerceAtLeast(100L))
            value = nowMs()
        }
    }
}

/**
 * Explicit E-Ink refresh clock for Airgap:
 * - While a session is active, refreshes once per minute right on the session's minute boundary.
 * - While online/idle, refreshes only at local midnight so "Today" rolls over cleanly.
 */
@Composable
fun rememberAirgapClock(activeSession: OfflineSession?): State<Long> {
    val startMs = activeSession?.startMs
    return rememberNow(active = true, startMs) { now ->
        if (startMs != null) {
            val elapsed = (now - startMs).coerceAtLeast(0L)
            60_000L - (elapsed % 60_000L) + 80L
        } else {
            val zone = ZoneId.systemDefault()
            val nextMidnight = Instant.ofEpochMilli(now)
                .atZone(zone)
                .toLocalDate()
                .plusDays(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
            (nextMidnight - now + 150L).coerceAtLeast(1_000L)
        }
    }
}

fun is24Hour(context: Context): Boolean = DateFormat.is24HourFormat(context)

fun formatClockTime(
    context: Context,
    epochMs: Long,
    h24: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val t = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalTime()
    return if (h24) {
        String.format(Locale.US, "%02d:%02d", t.hour, t.minute)
    } else {
        val h = if (t.hour % 12 == 0) 12 else t.hour % 12
        val suffix = context.getString(if (t.hour < 12) R.string.time_am else R.string.time_pm)
        String.format(Locale.US, "%d:%02d %s", h, t.minute, suffix)
    }
}

fun formatTimeRange(
    context: Context,
    startMs: Long,
    endMs: Long?,
    today: LocalDate,
    h24: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val startZdt = Instant.ofEpochMilli(startMs).atZone(zone)
    val startDate = startZdt.toLocalDate()
    val dateLabel = when (startDate) {
        today -> context.getString(R.string.date_today)
        today.minusDays(1) -> context.getString(R.string.date_yesterday)
        else -> startDate.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
    }
    val startClock = formatClockTime(context, startMs, h24, zone)
    if (endMs == null) return context.getString(R.string.date_range_now, dateLabel, startClock)
    val endClock = formatClockTime(context, endMs, h24, zone)
    val endDate = Instant.ofEpochMilli(endMs).atZone(zone).toLocalDate()
    return if (endDate != startDate) {
        context.getString(R.string.date_range_next_day, dateLabel, startClock, endClock)
    } else {
        context.getString(R.string.date_range_same_day, dateLabel, startClock, endClock)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AppBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    TopAppBarMMD(
        title = { TextMMD(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                        tint = Color.Black,
                    )
                }
            }
        },
        actions = { actions() },
    )
}

/** Fixed-width cell text so changing digits do not shift adjacent glyphs on E-Ink. */
@Composable
fun FixedDigits(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Bold,
) {
    val density = LocalDensity.current
    val digit = with(density) { (size * 0.58f).toDp() }
    val letter = with(density) { (size * 0.56f).toDp() }
    val narrow = with(density) { (size * 0.28f).toDp() }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        text.forEach { c ->
            val cellWidth = when {
                c.isDigit() -> digit
                c == ' ' || c == ':' -> narrow
                c == 'm' -> with(density) { (size * 0.72f).toDp() }
                else -> letter
            }
            Box(Modifier.width(cellWidth), contentAlignment = Alignment.Center) {
                TextMMD(c.toString(), fontSize = size, fontWeight = weight, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Filled black when selected, 2dp black outline when unselected. */
@Composable
fun ChoiceButton(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val padding = PaddingValues(horizontal = 4.dp)
    if (selected) {
        ButtonMMD(
            onClick = onClick,
            modifier = modifier.height(48.dp),
            contentPadding = padding,
        ) {
            TextMMD(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    } else {
        OutlinedButtonMMD(
            onClick = onClick,
            modifier = modifier.height(48.dp),
            border = BorderStroke(2.dp, Color.Black),
            contentPadding = padding,
        ) {
            TextMMD(text, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
    }
}

/** Compact monochrome pill badge (filled black for emphasis, 2dp outlined for calm states). */
@Composable
fun TagChip(
    text: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(6.dp)
    val bg = if (filled) Color.Black else Color.White
    val fg = if (filled) Color.White else Color.Black
    Box(
        modifier = modifier
            .background(bg, shape)
            .border(2.dp, Color.Black, shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextMMD(
            text = text,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** Compact inline source tag (`HW`, `AIR`, `MAN`). */
@Composable
fun SourceTag(source: SessionSource, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .background(Color.White, shape)
            .border(1.5.dp, Color.Black, shape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextMMD(
            text = source.shortTag,
            color = Color.Black,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** Equal-height monochrome bordered stat box for 3-column summary strips. */
@Composable
fun StatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = modifier
            .height(76.dp)
            .background(Color.White, shape)
            .border(2.dp, Color.Black, shape)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        TextMMD(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        TextMMD(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** Pure-black dotted rounded-rect border (no grey!) for locked badges or soft grouping. */
fun Modifier.dottedBorder(
    strokeWidth: Dp,
    color: Color = Color.Black,
    cornerRadius: Dp = 8.dp,
): Modifier = this.drawBehind {
    val strokePx = strokeWidth.toPx()
    val radiusPx = cornerRadius.toPx()
    val half = strokePx / 2f
    val dotPx = (strokePx * 2f).coerceAtLeast(3f)
    val gapPx = (strokePx * 3f).coerceAtLeast(5f)
    drawRoundRect(
        color = color,
        topLeft = Offset(half, half),
        size = Size(size.width - strokePx, size.height - strokePx),
        cornerRadius = CornerRadius(radiusPx, radiusPx),
        style = Stroke(
            width = strokePx,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dotPx, gapPx), 0f),
        ),
    )
}

/** Pure black-and-white E-Ink confirmation dialog (3dp border, 0dp elevation, instant). */
@Composable
fun EinkDialog(
    title: String,
    onDismiss: () -> Unit,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(8.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .background(Color.White, shape)
                .border(3.dp, Color.Black, shape)
                .padding(20.dp),
        ) {
            TextMMD(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))
            body()
            Spacer(Modifier.height(20.dp))
            ButtonMMD(
                onClick = onPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                TextMMD(primaryLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            if (secondaryLabel != null && onSecondary != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedButtonMMD(
                    onClick = onSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD(secondaryLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}
