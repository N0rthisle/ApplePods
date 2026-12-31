/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.data.CustomEq
import io.github.n0rthisle.applepods.utils.SPECTRUM_BARS
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private val orange = Color(0xFFFF9E30)
private val yellow = Color(0xFFFFE34A)
private val green = Color(0xFF35E695)
private val cyan = Color(0xFF00EBD8)
private val blue = Color(0xFF00ACFB)
private val bandNames = listOf("低", "中", "高")
private val thumbInset = 13.dp

@Composable
internal fun EqualizerGraph(
    eq: CustomEq,
    enabled: Boolean,
    spectrum: State<FloatArray?>,
    background: Color,
    onCommit: (Int, Int, Int) -> Unit,
) {
    val current by rememberUpdatedState(eq)
    val commit by rememberUpdatedState(onCommit)
    var drag by remember(enabled) { mutableStateOf<BandDrag?>(null) }

    // Earbud reports can arrive during a gesture. Keep the thumb under the finger.
    fun level(index: Int): Float = drag?.takeIf { it.index == index }?.level ?: current.band(index).toFloat()
    LaunchedEffect(drag) {
        val active = drag ?: return@LaunchedEffect
        while (drag === active) {
            active.submit(commit)
            delay(100)
        }
    }

    val guide = MiuixTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().height(178.dp).drawWithCache {
        val inset = thumbInset.toPx()
        val bottom = size.height - inset
        val lane = size.width / 3
        val curve = Brush.verticalGradient(listOf(orange, yellow, green, cyan, blue), inset, bottom)
        val glow = Brush.verticalGradient(listOf(Color.Transparent, guide.copy(alpha = 0.1f), Color.Transparent))
        val barGradient = Brush.verticalGradient(
            0f to orange, 0.12f to yellow, 0.24f to green, 0.31f to cyan, 0.5f to blue,
            0.69f to cyan, 0.76f to green, 0.88f to yellow, 1f to orange,
        )
        val step = size.width / SPECTRUM_BARS
        val barWidth = minOf(step * 0.85f, 6.dp.toPx())
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        val path = Path()
        val outline = Stroke(6.dp.toPx())
        val stroke = Stroke(3.dp.toPx())
        fun x(i: Int) = lane * (i + 0.5f)
        fun y(i: Int) = bottom - (bottom - inset) * level(i) / 100
        onDrawBehind {
            val active = drag?.index ?: -1
            drawRect(glow, Offset(lane * (if (active < 0) 1 else active), 0f), Size(lane, size.height))
            for (i in 0..2) {
                drawLine(guide.copy(alpha = 0.32f), Offset(x(i), 0f), Offset(x(i), size.height),
                    strokeWidth = 1.dp.toPx(), pathEffect = dash)
            }
            val bars = spectrum.value
            for (i in 0 until SPECTRUM_BARS) {
                val cx = (i + 0.5f) * step
                val half = (bars?.get(i) ?: 0f) * (center.y - barWidth / 2)
                if (half < 0.5f) drawCircle(blue, barWidth / 2, Offset(cx, center.y))
                else drawLine(barGradient, Offset(cx, center.y - half), Offset(cx, center.y + half),
                    strokeWidth = barWidth, cap = StrokeCap.Round)
            }
            path.reset()
            path.moveTo(0f, y(0))
            path.lineTo(x(0), y(0))
            for (i in 1..2) {
                path.cubicTo(x(i - 1) + lane * 0.38f, y(i - 1), x(i) - lane * 0.38f, y(i), x(i), y(i))
            }
            path.lineTo(size.width, y(2))
            drawPath(path, background, style = outline)
            drawPath(path, curve, style = stroke)
            for (i in 0..2) {
                val point = Offset(x(i), y(i))
                val radius = (if (active == i) 11.dp else 8.dp).toPx()
                drawCircle(background, radius + 2.dp.toPx(), point)
                drawCircle(curve, radius, point)
            }
        }
    }) {
        bandNames.forEachIndexed { index, label ->
            val gesture = if (!enabled) Modifier else Modifier.pointerInput(enabled) {
                val inset = thumbInset.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (drag != null) return@awaitEachGesture
                    val active = BandDrag(index, current)
                    val travel = size.height - 2 * inset
                    val thumbY = inset + travel * (1f - active.level / 100)
                    val offset = (down.position.y - thumbY).takeIf { abs(it) < 24.dp.toPx() } ?: 0f
                    down.consume()
                    val finished = verticalDrag(down.id) { change ->
                        change.consume()
                        if (drag == null || drag === active) {
                            active.level = (100 * (1 - (change.position.y - offset - inset) / travel)).coerceIn(0f, 100f)
                            drag = active
                        }
                    }
                    if (drag === active) {
                        if (finished) active.submit(commit)
                        drag = null
                    }
                }
            }
            Spacer(Modifier.weight(1f).fillMaxHeight().then(gesture).semantics {
                contentDescription = label + "音"
                progressBarRangeInfo = ProgressBarRangeInfo(level(index).roundToInt().toFloat(), 0f..100f, 99)
                if (!enabled) disabled() else setProgress { value ->
                    BandDrag(index, current).apply { level = value.coerceIn(0f, 100f) }.submit(commit)
                }
            })
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        bandNames.forEach { label ->
            Text(label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
        }
    }
}

private fun CustomEq.band(index: Int) = when (index) {
    0 -> low
    1 -> mid
    else -> high
}

internal class BandDrag(val index: Int, private val start: CustomEq) {
    var level by mutableFloatStateOf(start.band(index).toFloat())
    private var last = start.band(index)

    fun submit(commit: (Int, Int, Int) -> Unit): Boolean {
        val value = level.roundToInt()
        if (value == last) return false
        last = value
        commit(if (index == 0) value else start.low,
            if (index == 1) value else start.mid,
            if (index == 2) value else start.high)
        return true
    }
}
