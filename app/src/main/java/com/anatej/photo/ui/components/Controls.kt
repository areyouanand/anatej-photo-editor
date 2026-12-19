package com.anatej.photo.ui.components

import androidx.compose.runtime.mutableLongStateOf
import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anatej.photo.ui.theme.Pal
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun rememberNoiseImage(): ImageBitmap {
    return remember {
        val size = 160
        val random = Random(19)
        val pixels = IntArray(size * size) {
            val v = 90 + random.nextInt(76)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

@Composable
fun AnatejBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val noise = rememberNoiseImage()
    Box(modifier.fillMaxSize().background(Pal.Bg)) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Pal.Accent.copy(alpha = 0.09f), Color.Transparent),
                    center = Offset(size.width * 0.85f, -size.height * 0.08f),
                    radius = size.width * 1.2f
                )
            )
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color.Transparent, Pal.Surface2.copy(alpha = 0.30f))
                )
            )
            drawRect(
                brush = ShaderBrush(ImageShader(noise, TileMode.Repeated, TileMode.Repeated)),
                alpha = 0.035f
            )
        }
        content()
    }
}

@Composable
fun ApertureMark(
    modifier: Modifier = Modifier,
    color: Color = Pal.Accent,
    animate: Boolean = true
) {
    val transition = rememberInfiniteTransition(label = "aperture")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (animate) 360f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 140_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "aperture-angle"
    )
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension / 2f
        val hair = 1.dp.toPx()
        rotate(angle) {
            drawCircle(color.copy(alpha = 0.20f), radius = radius * 0.97f, style = Stroke(hair))
            drawCircle(color.copy(alpha = 0.09f), radius = radius * 0.80f, style = Stroke(hair))
            for (i in 0 until 24) {
                val a = Math.toRadians(i * 15.0)
                val inner = radius * if (i % 6 == 0) 0.86f else 0.935f
                val outer = radius * 0.985f
                drawLine(
                    color = color.copy(alpha = if (i % 6 == 0) 0.40f else 0.16f),
                    start = Offset(cx + cos(a).toFloat() * inner, cy + sin(a).toFloat() * inner),
                    end = Offset(cx + cos(a).toFloat() * outer, cy + sin(a).toFloat() * outer),
                    strokeWidth = hair
                )
            }
            for (i in 0 until 6) {
                drawArc(
                    color = color.copy(alpha = 0.14f),
                    startAngle = i * 60f + 8f,
                    sweepAngle = 52f,
                    useCenter = false,
                    topLeft = Offset(cx - radius * 0.62f, cy - radius * 0.62f),
                    size = Size(radius * 1.24f, radius * 1.24f),
                    style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            drawCircle(color.copy(alpha = 0.5f), radius = radius * 0.11f, style = Stroke(1.dp.toPx()))
            drawCircle(color.copy(alpha = 0.8f), radius = radius * 0.012f)
        }
    }
}

@Composable
fun AnatejButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = true,
    compact: Boolean = false
) {
    val shape = RoundedCornerShape(if (compact) 12.dp else 16.dp)
    val bg = when {
        !enabled -> Pal.Surface3
        filled -> Pal.Accent
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> Pal.TextDim.copy(alpha = 0.6f)
        filled -> Pal.AccentInk
        else -> Pal.Accent
    }
    var base = modifier
        .clip(shape)
        .background(bg)
    if (!filled) {
        base = base.border(1.dp, if (enabled) Pal.Accent.copy(alpha = 0.55f) else Pal.Line, shape)
    }
    Box(
        modifier = base
            .clickable(enabled = enabled) { onClick() }
            .padding(
                horizontal = if (compact) 12.dp else 18.dp,
                vertical = if (compact) 8.dp else 13.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

/**
 * Scroll-safe slider: claims horizontal drags only, leaves vertical drags to the parent
 * scroll container, and resets to [defaultValue] on double tap (label or track).
 */
@Composable
fun ValueSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    format: (Float) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false,
    defaultValue: Float = if (0f in range) 0f else range.start
) {
    val haptics = LocalHapticFeedback.current
    var lastTapUpMs by remember { mutableLongStateOf(0L) }
    val start = range.start
    val end = range.endInclusive
    val trackHeight = if (compact) 34.dp else 40.dp

    fun maybeReset(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTapUpMs < 320L) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onChange(defaultValue)
            lastTapUpMs = 0L
            return true
        }
        lastTapUpMs = now
        return false
    }

    Column(modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.38f)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled) { maybeReset() }
                .padding(vertical = 1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = Pal.Text.copy(alpha = 0.88f)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = format(value),
                style = MaterialTheme.typography.labelMedium,
                color = Pal.Accent
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .pointerInput(start, end, enabled, defaultValue) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        fun setFromX(x: Float) {
                            val fraction = (x / size.width).coerceIn(0f, 1f)
                            onChange(start + fraction * (end - start))
                        }
                        var horizontal = false
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (!moved) maybeReset()
                                break
                            }
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!horizontal) {
                                val slop = viewConfiguration.touchSlop
                                if (dx * dx + dy * dy >= slop * slop) {
                                    moved = true
                                    if (abs(dx) > abs(dy)) {
                                        horizontal = true
                                        change.consume()
                                        setFromX(change.position.x)
                                    } else {
                                        break
                                    }
                                }
                            } else {
                                change.consume()
                                setFromX(change.position.x)
                            }
                        }
                    }
                }
        ) {
            val cy = size.height / 2f
            val left = 8.dp.toPx()
            val right = size.width - left
            val usable = (right - left).coerceAtLeast(1f)
            val fraction = if (end > start) ((value - start) / (end - start)).coerceIn(0f, 1f) else 0f
            val px = left + usable * fraction
            drawLine(
                color = Pal.Surface3,
                start = Offset(left, cy),
                end = Offset(right, cy),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = Pal.Accent,
                start = Offset(left, cy),
                end = Offset(px, cy),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            if (start < 0f && end > 0f) {
                val zeroX = left + usable * ((0f - start) / (end - start))
                drawCircle(Color.White.copy(alpha = 0.28f), radius = 1.8.dp.toPx(), center = Offset(zeroX, cy))
            }
            drawCircle(Pal.Accent.copy(alpha = 0.20f), radius = 12.dp.toPx(), center = Offset(px, cy))
            drawCircle(Pal.Accent, radius = 7.dp.toPx(), center = Offset(px, cy))
            drawCircle(Pal.AccentInk, radius = 2.dp.toPx(), center = Offset(px, cy))
        }
    }
}

@Composable
fun AnatejSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Pal.AccentInk,
            checkedTrackColor = Pal.Accent,
            uncheckedThumbColor = Pal.TextDim,
            uncheckedTrackColor = Pal.Surface3,
            uncheckedBorderColor = Pal.Line,
            disabledCheckedTrackColor = Pal.Surface3,
            disabledUncheckedTrackColor = Pal.Surface2
        )
    )
}

@Composable
fun MonoLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Pal.TextDim,
    size: androidx.compose.ui.unit.TextUnit = 9.5.sp
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = size),
        color = color,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        maxLines = 2
    )
}

@Composable
fun PillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(100)
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(if (selected) Pal.Accent else Pal.Surface2)
            .border(1.dp, if (selected) Pal.Accent else Pal.Line, shape)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) Pal.AccentInk else Pal.TextDim,
            maxLines = 1
        )
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = Pal.Line) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

@Composable
fun VerticalSpacer(height: Dp) {
    Spacer(Modifier.height(height))
}
