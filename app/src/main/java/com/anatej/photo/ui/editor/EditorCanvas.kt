package com.anatej.photo.ui.editor

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.anatej.photo.engine.PhotoRenderer
import com.anatej.photo.model.Adjustments
import com.anatej.photo.model.CropRect
import com.anatej.photo.model.Look
import com.anatej.photo.model.Lut3D
import com.anatej.photo.model.PortraitLight
import com.anatej.photo.model.SquareBgStyle
import com.anatej.photo.ui.components.rememberNoiseImage
import com.anatej.photo.ui.theme.Pal
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private fun fitRect(canvasWidth: Float, canvasHeight: Float, contentW: Float, contentH: Float): Rect {
    if (contentW <= 0f || contentH <= 0f) return Rect.Zero
    val scale = min(canvasWidth / contentW, canvasHeight / contentH)
    val width = contentW * scale
    val height = contentH * scale
    val left = (canvasWidth - width) / 2f
    val top = (canvasHeight - height) / 2f
    return Rect(left, top, left + width, top + height)
}

internal fun straightenZoom(degrees: Float, width: Float, height: Float): Float {
    val a = abs(degrees)
    if (a <= 0.05f) return 1f
    val rad = Math.toRadians(a.toDouble())
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    val ratio = if (width > 0f && height > 0f) max(width / height, height / width) else 1f
    return (c + ratio * s).coerceIn(1f, 2.6f)
}

private fun clampTo(value: Float, min: Float, max: Float): Float =
    if (max <= min) min else value.coerceIn(min, max)

private const val HANDLE_NONE = 0
private const val HANDLE_TL = 1
private const val HANDLE_TR = 2
private const val HANDLE_BL = 3
private const val HANDLE_BR = 4
private const val HANDLE_T = 5
private const val HANDLE_B = 6
private const val HANDLE_L = 7
private const val HANDLE_R = 8
private const val HANDLE_MOVE = 9

@Composable
fun EditorCanvas(
    bitmap: Bitmap,
    adjustments: Adjustments,
    look: Look,
    lookStrength: Float,
    light: PortraitLight,
    lutPreview: Bitmap?,
    modifier: Modifier = Modifier,
    lut: Lut3D? = null,
    lutStrength: Float = 1f,
    subjectMask: Bitmap?,
    relightOverlay: Bitmap?,
    relightShadow: Bitmap?,
    bloomOverlay: Bitmap? = null,
    compare: Boolean,
    compareSplit: Boolean = false,
    splitFraction: Float = 0.5f,
    onSplitChange: (Float) -> Unit = {},
    lightEditable: Boolean,
    cropEditable: Boolean = false,
    crop: CropRect = CropRect.Full,
    onCropChange: (CropRect) -> Unit = {},
    squarePic: Boolean = false,
    squareBgStyle: SquareBgStyle = SquareBgStyle.Blur,
    squareBg: Bitmap? = null,
    showMask: Boolean = false,
    zoom: Float,
    pan: Offset,
    onTransform: (Float, Offset) -> Unit,
    studio: com.anatej.photo.model.StudioRecipe = com.anatej.photo.model.StudioRecipe(),
    onPhotoTap: () -> Unit = {},
    onCompareHold: (Boolean) -> Unit,
    onLightPosition: (Float, Float) -> Unit
) {
    val display = if (compare) bitmap else (lutPreview ?: bitmap)
    val gpuLutActive = !compare && lut != null && lutPreview == null && lutStrength > 0.001f && Build.VERSION.SDK_INT >= 33
    val gpuLutAtlas = remember(lut, gpuLutActive) {
        if (gpuLutActive) GpuLut.buildAtlas(lut) else null
    }
    val gpuLutRenderer = remember(display, gpuLutAtlas) {
        if (Build.VERSION.SDK_INT >= 33 && gpuLutAtlas != null && lut != null) {
            val r = GpuLut.Renderer(display, gpuLutAtlas, lut.size)
            if (r.active) r else null
        } else null
    }
    val previewMatrix = remember(adjustments, look, lookStrength) {
        PhotoRenderer.previewMatrix(adjustments, look, lookStrength)
    }
    val sourceImage = remember(bitmap) { bitmap.asImageBitmap() }
    val displayImage = remember(display) { display.asImageBitmap() }
    val maskImage = remember(subjectMask) { subjectMask?.asImageBitmap() }
    val overlayImage = remember(relightOverlay) { relightOverlay?.asImageBitmap() }
    val bloomImage = remember(bloomOverlay) { bloomOverlay?.asImageBitmap() }
    val shadowImage = remember(relightShadow) { relightShadow?.asImageBitmap() }
    val squareBgImage = remember(squareBg) { squareBg?.asImageBitmap() }
    val noise = rememberNoiseImage()
    val stock = remember(look, lookStrength) { look.scaled(lookStrength) }
    val filter = remember(previewMatrix) {
        ColorFilter.colorMatrix(ColorMatrix(previewMatrix))
    }
    val halationFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    1.25f, 0.15f, 0f, 0f, 0f,
                    0.08f, 0.36f, 0f, 0f, 0f,
                    0f, 0.04f, 0.08f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }
    val vignette = (adjustments.vignette + stock.vignette).coerceIn(0f, 1f)
    val grain = (adjustments.grain + stock.grain).coerceIn(0f, 1f)
    val sharpness = (adjustments.sharpness + stock.sharpness).coerceIn(-1f, 1f)
    val bloom = (adjustments.bloom + stock.bloom).coerceIn(0f, 1f)
    val halation = (adjustments.halation + stock.halation).coerceIn(0f, 1f)
    val lightOn = light.enabled && !compare
    val useMask = light.subjectOnly && maskImage != null
    val backgroundDim = adjustments.backgroundDim.coerceIn(0f, 1f)

    val zoomNow by rememberUpdatedState(zoom)
    val panNow by rememberUpdatedState(pan)
    val transformNow by rememberUpdatedState(onTransform)
    val cropNow by rememberUpdatedState(crop)
    val cropCallback by rememberUpdatedState(onCropChange)
    val cropEditableNow by rememberUpdatedState(cropEditable)
    val currentTap by rememberUpdatedState(onPhotoTap)
    val compareSplitNow by rememberUpdatedState(compareSplit)
    val splitCallback by rememberUpdatedState(onSplitChange)

    val gestureModifier = Modifier
        .pointerInput(bitmap, display, lightEditable, light.enabled, cropEditable, compareSplit) {
            val viewportW = size.width.toFloat()
            val viewportH = size.height.toFloat()
            val fullBase = fitRect(viewportW, viewportH, display.width.toFloat(), display.height.toFloat())

            fun activeBase(): Rect {
                val c = cropNow
                return if (!cropEditableNow && c.isCropped) {
                    fitRect(viewportW, viewportH, c.width * display.width.toFloat(), c.height * display.height.toFloat())
                } else fullBase
            }

            fun clampPan(candidate: Offset, zoomValue: Float): Offset {
                val base = activeBase()
                if (zoomValue <= 1.001f || base.width <= 0f || base.height <= 0f) return Offset.Zero
                val maxX = ((base.width * zoomValue - viewportW) / 2f).coerceAtLeast(0f)
                val maxY = ((base.height * zoomValue - viewportH) / 2f).coerceAtLeast(0f)
                return Offset(candidate.x.coerceIn(-maxX, maxX), candidate.y.coerceIn(-maxY, maxY))
            }

            fun currentViewRect(): Rect {
                val base = activeBase()
                val w = base.width * zoomNow
                val h = base.height * zoomNow
                val cx = viewportW / 2f + panNow.x
                val cy = viewportH / 2f + panNow.y
                return Rect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
            }

            fun placeLight(position: Offset) {
                val vr = currentViewRect()
                if (vr.width <= 0f || vr.height <= 0f) return
                val c = cropNow
                var ux = position.x
                var uy = position.y
                val deg = if (!cropEditableNow) c.straighten else 0f
                if (abs(deg) > 0.05f) {
                    val sZoom = straightenZoom(deg, vr.width, vr.height)
                    val dx = (position.x - vr.center.x) / sZoom
                    val dy = (position.y - vr.center.y) / sZoom
                    val rad = Math.toRadians(deg.toDouble())
                    val cs = cos(rad).toFloat()
                    val sn = sin(rad).toFloat()
                    ux = vr.center.x + dx * cs + dy * sn
                    uy = vr.center.y - dx * sn + dy * cs
                }
                val nx: Float
                val ny: Float
                if (!cropEditableNow && c.isCropped) {
                    nx = c.left + (ux - vr.left) / vr.width * c.width
                    ny = c.top + (uy - vr.top) / vr.height * c.height
                } else {
                    nx = (ux - vr.left) / vr.width
                    ny = (uy - vr.top) / vr.height
                }
                onLightPosition(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
            }

            fun detectCropHandle(pos: Offset, rect: Rect, c: CropRect): Int {
                val cl = rect.left + c.left * rect.width
                val ct = rect.top + c.top * rect.height
                val cr = rect.left + c.right * rect.width
                val cb = rect.top + c.bottom * rect.height
                val hit = 34.dp.toPx()
                fun dist(x: Float, y: Float) = hypot(pos.x - x, pos.y - y)
                val dTL = dist(cl, ct)
                val dTR = dist(cr, ct)
                val dBL = dist(cl, cb)
                val dBR = dist(cr, cb)
                val minCorner = min(min(dTL, dTR), min(dBL, dBR))
                if (minCorner <= hit) {
                    return when (minCorner) {
                        dTL -> HANDLE_TL
                        dTR -> HANDLE_TR
                        dBL -> HANDLE_BL
                        else -> HANDLE_BR
                    }
                }
                val inX = pos.x in (cl - hit)..(cr + hit)
                val inY = pos.y in (ct - hit)..(cb + hit)
                if (inX && abs(pos.y - ct) <= hit * 0.75f) return HANDLE_T
                if (inX && abs(pos.y - cb) <= hit * 0.75f) return HANDLE_B
                if (inY && abs(pos.x - cl) <= hit * 0.75f) return HANDLE_L
                if (inY && abs(pos.x - cr) <= hit * 0.75f) return HANDLE_R
                return HANDLE_MOVE
            }

            fun applyCropDrag(handle: Int, dxNorm: Float, dyNorm: Float) {
                val c = cropNow
                val minSize = 0.10f
                val photoAspect = (display.width.toFloat() / display.height.toFloat()).coerceAtLeast(0.05f)
                val lockedRatio = when {
                    c.aspectLock < 0f -> 1f
                    c.aspectLock > 0f -> (c.aspectLock / photoAspect).coerceAtLeast(0.05f)
                    else -> 0f
                }
                var l = c.left
                var t = c.top
                var r = c.right
                var b = c.bottom
                if (handle == HANDLE_MOVE) {
                    val w = c.width
                    val h = c.height
                    l = clampTo(l + dxNorm, 0f, 1f - w)
                    t = clampTo(t + dyNorm, 0f, 1f - h)
                    cropCallback(c.copy(left = l, top = t, right = l + w, bottom = t + h))
                    return
                }
                if (lockedRatio <= 0f) {
                    when (handle) {
                        HANDLE_TL -> {
                            l = clampTo(l + dxNorm, 0f, r - minSize)
                            t = clampTo(t + dyNorm, 0f, b - minSize)
                        }
                        HANDLE_TR -> {
                            r = clampTo(r + dxNorm, l + minSize, 1f)
                            t = clampTo(t + dyNorm, 0f, b - minSize)
                        }
                        HANDLE_BL -> {
                            l = clampTo(l + dxNorm, 0f, r - minSize)
                            b = clampTo(b + dyNorm, t + minSize, 1f)
                        }
                        HANDLE_BR -> {
                            r = clampTo(r + dxNorm, l + minSize, 1f)
                            b = clampTo(b + dyNorm, t + minSize, 1f)
                        }
                        HANDLE_T -> t = clampTo(t + dyNorm, 0f, b - minSize)
                        HANDLE_B -> b = clampTo(b + dyNorm, t + minSize, 1f)
                        HANDLE_L -> l = clampTo(l + dxNorm, 0f, r - minSize)
                        HANDLE_R -> r = clampTo(r + dxNorm, l + minSize, 1f)
                    }
                    cropCallback(c.copy(left = l, top = t, right = r, bottom = b))
                } else {
                    val minW = max(minSize, minSize * lockedRatio)
                    when (handle) {
                        HANDLE_BR, HANDLE_R, HANDLE_B -> {
                            val maxW = min(1f - l, (1f - t) * lockedRatio)
                            val deltaW = if (handle == HANDLE_B) dyNorm * lockedRatio else dxNorm
                            val newW = clampTo(r - l + deltaW, minW.coerceAtMost(maxW), maxW)
                            r = l + newW
                            b = t + newW / lockedRatio
                        }
                        HANDLE_TL, HANDLE_L, HANDLE_T -> {
                            val maxW = min(r, b * lockedRatio)
                            val deltaW = if (handle == HANDLE_T) -dyNorm * lockedRatio else -dxNorm
                            val newW = clampTo(r - l + deltaW, minW.coerceAtMost(maxW), maxW)
                            l = r - newW
                            t = b - newW / lockedRatio
                        }
                        HANDLE_TR -> {
                            val maxW = min(1f - l, b * lockedRatio)
                            val newW = clampTo(r - l + dxNorm, minW.coerceAtMost(maxW), maxW)
                            r = l + newW
                            t = b - newW / lockedRatio
                        }
                        HANDLE_BL -> {
                            val maxW = min(r, (1f - t) * lockedRatio)
                            val newW = clampTo(r - l - dxNorm, minW.coerceAtMost(maxW), maxW)
                            l = r - newW
                            b = t + newW / lockedRatio
                        }
                    }
                    cropCallback(c.copy(left = l, top = t, right = r, bottom = b))
                }
            }

            fun transform(centroid: Offset, panChange: Offset, zoomChange: Float) {
                val oldZoom = zoomNow.coerceAtLeast(0.001f)
                val newZoom = (zoomNow * zoomChange).coerceIn(1f, 6f)
                val centerX = viewportW / 2f
                val centerY = viewportH / 2f
                val oldCx = centerX + panNow.x
                val oldCy = centerY + panNow.y
                val scale = newZoom / oldZoom
                val newCx = centroid.x + (oldCx - centroid.x) * scale + panChange.x
                val newCy = centroid.y + (oldCy - centroid.y) * scale + panChange.y
                transformNow(newZoom, clampPan(Offset(newCx - centerX, newCy - centerY), newZoom))
            }

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var mode = 0 // 0 undecided, 1 light, 2 pan, 3 transform, 4 crop-handle
                var cropHandle = HANDLE_NONE
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2) {
                        mode = 3
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val centroid = event.calculateCentroid(useCurrent = true)
                        if (zoomChange != 1f || panChange != Offset.Zero) {
                            transform(centroid, panChange, zoomChange)
                        }
                        event.changes.forEach { it.consume() }
                    } else {
                        val change = pressed.first()
                        if (compareSplitNow) {
                            val f = (change.position.x / viewportW).coerceIn(0.05f, 0.95f)
                            splitCallback(f)
                            change.consume()
                            continue
                        }
                        when (mode) {
                            3 -> {
                                val delta = change.position - change.previousPosition
                                if (delta != Offset.Zero) {
                                    transformNow(zoomNow, clampPan(panNow + delta, zoomNow))
                                    change.consume()
                                }
                            }
                            0 -> {
                                val total = change.position - down.position
                                if (total.getDistance() > viewConfiguration.touchSlop) {
                                    if (cropEditableNow) {
                                        mode = 4
                                        val rectNow = currentViewRect()
                                        cropHandle = detectCropHandle(down.position, rectNow, cropNow)
                                        if (rectNow.width > 0f && rectNow.height > 0f) {
                                            applyCropDrag(cropHandle, total.x / rectNow.width, total.y / rectNow.height)
                                        }
                                    } else if (lightEditable && light.enabled) {
                                        mode = 1
                                        placeLight(change.position)
                                    } else {
                                        mode = 2
                                        transformNow(zoomNow, clampPan(panNow + total, zoomNow))
                                    }
                                    change.consume()
                                }
                            }
                            1 -> {
                                placeLight(change.position)
                                change.consume()
                            }
                            2 -> {
                                val delta = change.position - change.previousPosition
                                if (delta != Offset.Zero) {
                                    transformNow(zoomNow, clampPan(panNow + delta, zoomNow))
                                    change.consume()
                                }
                            }
                            4 -> {
                                val delta = change.position - change.previousPosition
                                if (delta != Offset.Zero) {
                                    val rectNow = currentViewRect()
                                    if (rectNow.width > 0f && rectNow.height > 0f) {
                                        applyCropDrag(cropHandle, delta.x / rectNow.width, delta.y / rectNow.height)
                                    }
                                    change.consume()
                                }
                            }
                        }
                    }
                }
            }
        }
        .pointerInput(cropEditable, compareSplit) {
            if (cropEditable || compareSplit) return@pointerInput
            detectTapGestures(
                onTap = { currentTap() },
                onPress = {
                    val result = kotlinx.coroutines.withTimeoutOrNull(
                        viewConfiguration.longPressTimeoutMillis
                    ) {
                        tryAwaitRelease()
                    }
                    if (result == null) {
                        onCompareHold(true)
                        tryAwaitRelease()
                        onCompareHold(false)
                    }
                }
            )
        }

    Canvas(modifier = modifier.then(gestureModifier)) {
        val showCroppedViewport = !cropEditable && crop.isCropped
        val effW = if (showCroppedViewport) crop.width * display.width else display.width.toFloat()
        val effH = if (showCroppedViewport) crop.height * display.height else display.height.toFloat()
        val base = fitRect(size.width, size.height, effW, effH)
        if (base.width <= 0f || base.height <= 0f) return@Canvas

        val drawW = base.width * zoom
        val drawH = base.height * zoom
        val centerX = size.width / 2f + pan.x
        val centerY = size.height / 2f + pan.y
        val sqSide = min(size.width, size.height) * zoom
        val sqRect = Rect(centerX - sqSide / 2f, centerY - sqSide / 2f, centerX + sqSide / 2f, centerY + sqSide / 2f)

        // Square Pic background (behind the fitted photo)
        if (squarePic && !cropEditable) {
            clipRect(sqRect.left, sqRect.top, sqRect.right, sqRect.bottom) {
                when (squareBgStyle) {
                    SquareBgStyle.Black -> drawRect(Color.Black, sqRect.topLeft, sqRect.size)
                    SquareBgStyle.White -> drawRect(Color.White, sqRect.topLeft, sqRect.size)
                    SquareBgStyle.Blur -> {
                        if (squareBgImage != null) {
                            drawImage(
                                image = squareBgImage,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(squareBgImage.width, squareBgImage.height),
                                dstOffset = IntOffset(sqRect.left.roundToInt(), sqRect.top.roundToInt()),
                                dstSize = IntSize(sqRect.width.roundToInt(), sqRect.height.roundToInt()),
                                colorFilter = filter,
                                filterQuality = FilterQuality.Medium
                            )
                        } else {
                            val coverScale = max(sqSide / display.width, sqSide / display.height)
                            val bgW = display.width * coverScale
                            val bgH = display.height * coverScale
                            val dstOff = IntOffset(
                                (sqRect.left - (bgW - sqSide) / 2f).roundToInt(),
                                (sqRect.top - (bgH - sqSide) / 2f).roundToInt()
                            )
                            drawImage(
                                image = displayImage,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(displayImage.width, displayImage.height),
                                dstOffset = dstOff,
                                dstSize = IntSize(bgW.roundToInt(), bgH.roundToInt()),
                                colorFilter = filter,
                                filterQuality = FilterQuality.Low
                            )
                        }
                    }
                }
            }
        }

        val viewRect = if (squarePic && !cropEditable) {
            val fitScale = min(sqSide / effW, sqSide / effH)
            val fw = effW * fitScale
            val fh = effH * fitScale
            Rect(
                sqRect.left + (sqSide - fw) / 2f,
                sqRect.top + (sqSide - fh) / 2f,
                sqRect.left + (sqSide + fw) / 2f,
                sqRect.top + (sqSide + fh) / 2f
            )
        } else {
            Rect(centerX - drawW / 2f, centerY - drawH / 2f, centerX + drawW / 2f, centerY + drawH / 2f)
        }

        fun DrawScope.renderGrade(
            clip: Rect,
            full: Rect,
            pivot: Offset,
            deg: Float,
            scale: Float,
            drawMask: Boolean,
            asOriginal: Boolean = compare
        ) {
            clipRect(clip.left, clip.top, clip.right, clip.bottom) {
                withTransform({
                    if (abs(deg) > 0.05f) {
                        rotate(deg, pivot)
                        scale(scale, scale, pivot)
                    }
                }) {
                    val renderer = gpuLutRenderer
                    if (!asOriginal && renderer != null && Build.VERSION.SDK_INT >= 33) {
                        drawIntoCanvas { canvas ->
                            renderer.draw(
                                canvas.nativeCanvas,
                                previewMatrix,
                                android.graphics.RectF(full.left, full.top, full.right, full.bottom),
                                display.width,
                                display.height,
                                lutStrength
                            )
                        }
                    } else {
                        drawImage(
                            image = if (asOriginal) sourceImage else displayImage,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(
                                if (asOriginal) bitmap.width else display.width,
                                if (asOriginal) bitmap.height else display.height
                            ),
                            dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                            dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                            colorFilter = if (asOriginal) null else filter,
                            filterQuality = FilterQuality.Medium
                        )
                    }

                    if (drawMask && showMask && !asOriginal && maskImage != null) {
                        drawImage(
                            image = maskImage,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(maskImage.width, maskImage.height),
                            dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                            dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                            colorFilter = ColorFilter.tint(Color(1f, 0.45f, 0.15f, 0.55f)),
                            filterQuality = FilterQuality.Medium
                        )
                    }

                    if (!asOriginal) {
                        val minDim = min(full.width, full.height)
                        if (lightOn) {
                            val lx = full.left + light.x * full.width
                            val ly = full.top + light.y * full.height
                            val radius = (light.radius.coerceIn(0.08f, 1.6f) * minDim).coerceAtLeast(1f)
                            val intensity = ((light.intensity / 100f) * 0.30f).coerceIn(0f, 1f)
                            val shadowX = full.left + (1f - light.x) * full.width
                            val shadowY = full.top + (1f - light.y) * full.height
                            val drawShadow: DrawScope.() -> Unit = {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(Color.Black.copy(alpha = intensity * 0.18f), Color.Transparent),
                                        center = Offset(shadowX, shadowY),
                                        radius = radius * 1.1f
                                    ),
                                    radius = radius * 1.1f,
                                    center = Offset(shadowX, shadowY),
                                    blendMode = BlendMode.Multiply
                                )
                            }
                            val drawRadialKey: DrawScope.() -> Unit = {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            Color(1f, 0.89f, 0.72f, alpha = intensity * 0.34f),
                                            Color(1f, 0.84f, 0.63f, alpha = intensity * 0.12f),
                                            Color.Transparent
                                        ),
                                        center = Offset(lx, ly),
                                        radius = radius * 0.85f
                                    ),
                                    radius = radius * 0.85f,
                                    center = Offset(lx, ly),
                                    blendMode = BlendMode.Screen
                                )
                            }
                            if (shadowImage != null) {
                                drawImage(
                                    image = shadowImage,
                                    srcOffset = IntOffset.Zero,
                                    srcSize = IntSize(shadowImage.width, shadowImage.height),
                                    dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                                    dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                                    blendMode = BlendMode.Multiply,
                                    filterQuality = FilterQuality.Medium
                                )
                            } else if (useMask) {
                                drawIntoCanvas { canvas ->
                                    canvas.saveLayer(full, Paint())
                                    drawShadow()
                                    drawImage(
                                        image = maskImage,
                                        srcOffset = IntOffset.Zero,
                                        srcSize = IntSize(maskImage.width, maskImage.height),
                                        dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                                        dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                                        blendMode = BlendMode.DstIn,
                                        filterQuality = FilterQuality.Medium
                                    )
                                    canvas.restore()
                                }
                            } else {
                                drawShadow()
                            }

                            if (overlayImage != null) {
                                drawImage(
                                    image = overlayImage,
                                    srcOffset = IntOffset.Zero,
                                    srcSize = IntSize(overlayImage.width, overlayImage.height),
                                    dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                                    dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                                    colorFilter = filter,
                                    filterQuality = FilterQuality.Medium
                                )
                            } else if (useMask) {
                                drawIntoCanvas { canvas ->
                                    canvas.saveLayer(full, Paint())
                                    drawRadialKey()
                                    drawImage(
                                        image = maskImage,
                                        srcOffset = IntOffset.Zero,
                                        srcSize = IntSize(maskImage.width, maskImage.height),
                                        dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                                        dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                                        blendMode = BlendMode.DstIn,
                                        filterQuality = FilterQuality.Medium
                                    )
                                    canvas.restore()
                                }
                            } else {
                                drawRadialKey()
                            }

                            if (lightEditable) {
                                val reticle = Offset(lx, ly)
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.88f),
                                    radius = 13.dp.toPx(),
                                    center = reticle,
                                    style = Stroke(1.2.dp.toPx())
                                )
                                drawLine(
                                    Color.White.copy(alpha = 0.55f),
                                    Offset(reticle.x - 18.dp.toPx(), reticle.y),
                                    Offset(reticle.x + 18.dp.toPx(), reticle.y),
                                    1.dp.toPx()
                                )
                                drawLine(
                                    Color.White.copy(alpha = 0.55f),
                                    Offset(reticle.x, reticle.y - 18.dp.toPx()),
                                    Offset(reticle.x, reticle.y + 18.dp.toPx()),
                                    1.dp.toPx()
                                )
                                drawCircle(Pal.Accent, radius = 2.8.dp.toPx(), center = reticle)
                            }
                        }

                        if (bloomImage != null && (bloom > 0.01f || halation > 0.01f || sharpness > 0.01f)) {
                            if (bloom > 0.01f) {
                                drawImage(
                                    image = bloomImage,
                                    srcOffset = IntOffset.Zero,
                                    srcSize = IntSize(bloomImage.width, bloomImage.height),
                                    dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                                    dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                                    alpha = (bloom * 0.35f).coerceIn(0f, 0.35f),
                                    blendMode = BlendMode.Screen,
                                    filterQuality = FilterQuality.Medium
                                )
                            }
                            if (halation > 0.01f) {
                                drawImage(
                                    image = bloomImage,
                                    srcOffset = IntOffset.Zero,
                                    srcSize = IntSize(bloomImage.width, bloomImage.height),
                                    dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                                    dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                                    alpha = (halation * 0.42f).coerceIn(0f, 0.44f),
                                    colorFilter = halationFilter,
                                    blendMode = BlendMode.Screen,
                                    filterQuality = FilterQuality.Medium
                                )
                            }
                            if (sharpness > 0.01f) {
                                drawImage(
                                    image = bloomImage,
                                    srcOffset = IntOffset.Zero,
                                    srcSize = IntSize(bloomImage.width, bloomImage.height),
                                    dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                                    dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                                    alpha = (sharpness * 0.5f).coerceIn(0f, 0.5f),
                                    blendMode = BlendMode.Overlay,
                                    filterQuality = FilterQuality.Medium
                                )
                            }
                        }
                        if (backgroundDim > 0.01f && maskImage != null) {
                            drawIntoCanvas { canvas ->
                                canvas.saveLayer(full, Paint())
                                drawRect(
                                    color = Color.Black.copy(alpha = backgroundDim * 0.72f),
                                    topLeft = full.topLeft,
                                    size = full.size
                                )
                                drawImage(
                                    image = maskImage,
                                    srcOffset = IntOffset.Zero,
                                    srcSize = IntSize(maskImage.width, maskImage.height),
                                    dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
                                    dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()),
                                    blendMode = BlendMode.DstOut,
                                    filterQuality = FilterQuality.Medium
                                )
                                canvas.restore()
                            }
                        }
                    }
                }

                if (!asOriginal) {
                    if (vignette > 0f) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0f to Color.Transparent,
                                    0.52f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.72f * vignette)
                                ),
                                center = Offset(clip.center.x, clip.center.y),
                                radius = max(clip.width, clip.height) * 0.74f
                            ),
                            topLeft = Offset(clip.left, clip.top),
                            size = Size(clip.width, clip.height)
                        )
                    }
                    if (grain > 0f) {
                        drawRect(
                            brush = ShaderBrush(ImageShader(noise, TileMode.Repeated, TileMode.Repeated)),
                            topLeft = Offset(clip.left, clip.top),
                            size = Size(clip.width, clip.height),
                            alpha = (grain * 0.14f).coerceIn(0f, 0.14f),
                            blendMode = BlendMode.Overlay
                        )
                    }
                }
            }
        }

        if (cropEditable) {
            // Full frame behind the crop box (dimmed) and the exact exported result inside it.
            clipRect(viewRect.left, viewRect.top, viewRect.right, viewRect.bottom) {
                drawImage(
                    image = displayImage,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(displayImage.width, displayImage.height),
                    dstOffset = IntOffset(viewRect.left.roundToInt(), viewRect.top.roundToInt()),
                    dstSize = IntSize(viewRect.width.roundToInt(), viewRect.height.roundToInt()),
                    colorFilter = filter,
                    alpha = 0.35f,
                    filterQuality = FilterQuality.Medium
                )
            }
            val cropRect = Rect(
                viewRect.left + crop.left * viewRect.width,
                viewRect.top + crop.top * viewRect.height,
                viewRect.left + crop.right * viewRect.width,
                viewRect.top + crop.bottom * viewRect.height
            )
            val fw = cropRect.width / crop.width
            val fh = cropRect.height / crop.height
            val fl = cropRect.left - crop.left * fw
            val ft = cropRect.top - crop.top * fh
            val fullRect = Rect(fl, ft, fl + fw, ft + fh)
            val deg = crop.straighten
            val sZoom = straightenZoom(deg, crop.width * display.width, crop.height * display.height)
            renderGrade(cropRect, fullRect, cropRect.center, deg, sZoom, true)
        } else {
            val fullRect = if (showCroppedViewport) {
                val fw = viewRect.width / crop.width
                val fh = viewRect.height / crop.height
                val fl = viewRect.left - crop.left * fw
                val ft = viewRect.top - crop.top * fh
                Rect(fl, ft, fl + fw, ft + fh)
            } else viewRect
            val deg = crop.straighten
            val sZoom = if (abs(deg) > 0.05f) straightenZoom(deg, effW, effH) else 1f
            renderGrade(viewRect, fullRect, viewRect.center, deg, sZoom, true)
            if (!compare && studio.border > 0f) {
                val bounds = if (squarePic) sqRect else viewRect
                val stroke = studio.border * min(bounds.width, bounds.height)
                drawRect(Color(studio.paper), bounds.topLeft + Offset(stroke/2, stroke/2),
                    androidx.compose.ui.geometry.Size(bounds.width-stroke, bounds.height-stroke), style = Stroke(stroke))
            }
            if (compareSplit) {
                val splitX = viewRect.left + viewRect.width * splitFraction.coerceIn(0.05f, 0.95f)
                val leftClip = Rect(viewRect.left, viewRect.top, splitX, viewRect.bottom)
                renderGrade(leftClip, fullRect, viewRect.center, deg, sZoom, true, asOriginal = true)
                drawLine(
                    color = Color.White.copy(alpha = 0.9f),
                    start = Offset(splitX, viewRect.top),
                    end = Offset(splitX, viewRect.bottom),
                    strokeWidth = 2.dp.toPx()
                )
                drawCircle(Color.Black.copy(alpha = 0.55f), radius = 16.dp.toPx(), center = Offset(splitX, viewRect.center.y))
                drawCircle(Pal.Accent, radius = 12.dp.toPx(), center = Offset(splitX, viewRect.center.y))
                drawLine(Color.White, Offset(splitX - 4.dp.toPx(), viewRect.center.y), Offset(splitX + 4.dp.toPx(), viewRect.center.y), 1.5.dp.toPx())
            }
        }

        if (squarePic && !cropEditable) {
            drawRect(
                color = Color.White.copy(alpha = 0.22f),
                topLeft = sqRect.topLeft,
                size = sqRect.size,
                style = Stroke(1.2f)
            )
        }

        if (cropEditable && !compare) {
            val cropRect = Rect(
                viewRect.left + crop.left * viewRect.width,
                viewRect.top + crop.top * viewRect.height,
                viewRect.left + crop.right * viewRect.width,
                viewRect.top + crop.bottom * viewRect.height
            )
            val dim = Color.Black.copy(alpha = 0.58f)
            if (cropRect.top > viewRect.top) {
                drawRect(dim, Offset(viewRect.left, viewRect.top), Size(viewRect.width, cropRect.top - viewRect.top))
            }
            if (cropRect.bottom < viewRect.bottom) {
                drawRect(dim, Offset(viewRect.left, cropRect.bottom), Size(viewRect.width, viewRect.bottom - cropRect.bottom))
            }
            if (cropRect.left > viewRect.left) {
                drawRect(dim, Offset(viewRect.left, cropRect.top), Size(cropRect.left - viewRect.left, cropRect.height))
            }
            if (cropRect.right < viewRect.right) {
                drawRect(dim, Offset(cropRect.right, cropRect.top), Size(viewRect.right - cropRect.right, cropRect.height))
            }

            val gridColor = Color.White.copy(alpha = 0.38f)
            val gridStroke = 1.dp.toPx()
            drawLine(gridColor, cropRect.topLeft + Offset(cropRect.width / 3f, 0f), cropRect.topLeft + Offset(cropRect.width / 3f, cropRect.height), gridStroke)
            drawLine(gridColor, cropRect.topLeft + Offset(cropRect.width * 2f / 3f, 0f), cropRect.topLeft + Offset(cropRect.width * 2f / 3f, cropRect.height), gridStroke)
            drawLine(gridColor, cropRect.topLeft + Offset(0f, cropRect.height / 3f), cropRect.topLeft + Offset(cropRect.width, cropRect.height / 3f), gridStroke)
            drawLine(gridColor, cropRect.topLeft + Offset(0f, cropRect.height * 2f / 3f), cropRect.topLeft + Offset(cropRect.width, cropRect.height * 2f / 3f), gridStroke)

            drawRect(
                color = Color.White.copy(alpha = 0.9f),
                topLeft = cropRect.topLeft,
                size = cropRect.size,
                style = Stroke(1.2.dp.toPx())
            )

            val arm = min(20.dp.toPx(), min(cropRect.width, cropRect.height) * 0.28f)
            val edgeBar = min(16.dp.toPx(), min(cropRect.width, cropRect.height) * 0.22f)
            val handleStroke = 3.5.dp.toPx()
            val handleColor = Pal.Accent
            drawLine(handleColor, cropRect.topLeft, cropRect.topLeft + Offset(arm, 0f), handleStroke, StrokeCap.Round)
            drawLine(handleColor, cropRect.topLeft, cropRect.topLeft + Offset(0f, arm), handleStroke, StrokeCap.Round)
            drawLine(handleColor, cropRect.topRight, cropRect.topRight + Offset(-arm, 0f), handleStroke, StrokeCap.Round)
            drawLine(handleColor, cropRect.topRight, cropRect.topRight + Offset(0f, arm), handleStroke, StrokeCap.Round)
            drawLine(handleColor, cropRect.bottomLeft, cropRect.bottomLeft + Offset(arm, 0f), handleStroke, StrokeCap.Round)
            drawLine(handleColor, cropRect.bottomLeft, cropRect.bottomLeft + Offset(0f, -arm), handleStroke, StrokeCap.Round)
            drawLine(handleColor, cropRect.bottomRight, cropRect.bottomRight + Offset(-arm, 0f), handleStroke, StrokeCap.Round)
            drawLine(handleColor, cropRect.bottomRight, cropRect.bottomRight + Offset(0f, -arm), handleStroke, StrokeCap.Round)

            val midX = cropRect.center.x
            val midY = cropRect.center.y
            drawLine(Color.White, Offset(midX - edgeBar / 2f, cropRect.top), Offset(midX + edgeBar / 2f, cropRect.top), handleStroke, StrokeCap.Round)
            drawLine(Color.White, Offset(midX - edgeBar / 2f, cropRect.bottom), Offset(midX + edgeBar / 2f, cropRect.bottom), handleStroke, StrokeCap.Round)
            drawLine(Color.White, Offset(cropRect.left, midY - edgeBar / 2f), Offset(cropRect.left, midY + edgeBar / 2f), handleStroke, StrokeCap.Round)
            drawLine(Color.White, Offset(cropRect.right, midY - edgeBar / 2f), Offset(cropRect.right, midY + edgeBar / 2f), handleStroke, StrokeCap.Round)
        }
    }
}
