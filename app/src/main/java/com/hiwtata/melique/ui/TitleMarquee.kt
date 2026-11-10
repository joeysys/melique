package com.hiwtata.melique.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private const val HOLD_START_MS = 1_800L
private const val HOLD_END_MS = 1_000L
private const val SPEED_DP_PER_SEC = 30f
private const val THRESHOLD_DP = 4f

/** Distances for a start-to-end title marquee. Short titles stay centered. */
data class TitleMarquee(
    val viewportPx: Float,
    val textPx: Float,
    val thresholdPx: Float = 0f,
) {
    val overflowPx: Float
        get() {
            if (viewportPx <= 0f || textPx <= 0f) return 0f
            val raw = textPx - viewportPx
            return if (raw > thresholdPx) raw else 0f
        }

    val startOffset: Float
        get() {
            if (viewportPx <= 0f || textPx <= 0f) return 0f
            val overflow = overflowPx
            return if (overflow > 0f) 0f else (viewportPx - textPx) / 2f
        }

    val endOffset: Float
        get() {
            val overflow = overflowPx
            return if (overflow > 0f) -overflow else startOffset
        }

    fun durationMs(speedPxPerSec: Float): Int {
        if (overflowPx <= 0f || speedPxPerSec <= 0f) return 0
        return ((overflowPx / speedPxPerSec) * 1000f).roundToInt().coerceAtLeast(1)
    }
}

@Composable
fun ScrollingTitle(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Normal,
) {
    val density = LocalDensity.current
    val thresholdPx = with(density) { THRESHOLD_DP.dp.toPx() }
    val speedPxPerSec = with(density) { SPEED_DP_PER_SEC.dp.toPx() }
    var viewportPx by remember { mutableFloatStateOf(0f) }
    var textPx by remember(text) { mutableFloatStateOf(0f) }
    val layout = TitleMarquee(viewportPx, textPx, thresholdPx)
    val offset = remember(text) { Animatable(0f) }

    LaunchedEffect(text, layout, speedPxPerSec) {
        offset.snapTo(layout.startOffset)
        if (layout.overflowPx <= 0f) return@LaunchedEffect
        val duration = layout.durationMs(speedPxPerSec)
        while (true) {
            delay(HOLD_START_MS)
            offset.animateTo(layout.endOffset, tween(duration, easing = LinearEasing))
            delay(HOLD_END_MS)
            offset.snapTo(layout.startOffset)
        }
    }

    Box(
        modifier
            .clipToBounds()
            .onSizeChanged { viewportPx = it.width.toFloat() },
    ) {
        Text(
            text = text,
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
            modifier = Modifier
                .wrapContentWidth(unbounded = true, align = Alignment.Start)
                .onSizeChanged { textPx = it.width.toFloat() }
                .offset { IntOffset(offset.value.roundToInt(), 0) },
        )
    }
}
