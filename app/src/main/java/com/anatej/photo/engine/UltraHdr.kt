package com.anatej.photo.engine

import androidx.core.graphics.scale
import android.graphics.Bitmap
import android.graphics.Gainmap
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Ultra HDR JPEG export (Android 14+). The SDR base is our normal rendered JPEG; a
 * single-channel highlight gainmap (quarter resolution) is attached so HDR displays can
 * expand highlights up to [RatioMax]× without changing the SDR appearance. On older
 * Android versions this falls back to a standard JPEG.
 */
object UltraHdr {

    private const val RatioMax = 2.6f

    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= 34

    fun encode(bitmap: Bitmap, quality: Int, output: OutputStream): Boolean {
        if (!isSupported) return bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
        val bytes = runCatching { UltraHdrApi34.encode(bitmap, quality) }.getOrNull()
        if (bytes != null && bytes.isNotEmpty()) {
            output.write(bytes)
            return true
        }
        return bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
    }

    @RequiresApi(34)
    private object UltraHdrApi34 {
        fun encode(bitmap: Bitmap, quality: Int): ByteArray {
            val target = if (bitmap.isMutable) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, true)
                ?: return bitmap.compressToBytes(quality)
            val gainmapBitmap = buildGainmapBitmap(target)
            val gainmap = Gainmap(gainmapBitmap).apply {
                setRatioMin(1f, 1f, 1f)
                setRatioMax(RatioMax, RatioMax, RatioMax)
                setGamma(1f, 1f, 1f)
                setEpsilonSdr(0f, 0f, 0f)
                setEpsilonHdr(0f, 0f, 0f)
                setDisplayRatioForFullHdr(RatioMax)
                setMinDisplayRatioForHdrTransition(1f)
            }
            target.setGainmap(gainmap)
            val out = ByteArrayOutputStream()
            val ok = target.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val detached = runCatching { target.setGainmap(null) }.isSuccess
            if (target !== bitmap) target.recycle()
            if (detached || target !== bitmap) gainmapBitmap.recycle()
            if (!ok) return bitmap.compressToBytes(quality)
            return out.toByteArray()
        }

        private fun Bitmap.compressToBytes(quality: Int): ByteArray {
            val out = ByteArrayOutputStream()
            compress(Bitmap.CompressFormat.JPEG, quality, out)
            return out.toByteArray()
        }

        private fun buildGainmapBitmap(source: Bitmap): Bitmap {
            val gw = max(1, source.width / 4)
            val gh = max(1, source.height / 4)
            val scaled = source.scale(gw, gh, true)
            val pixels = IntArray(gw * gh)
            scaled.getPixels(pixels, 0, gw, 0, 0, gw, gh)
            if (scaled !== source) scaled.recycle()
            val out = IntArray(gw * gh)
            for (i in pixels.indices) {
                val c = pixels[i]
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val peak = max(luma, 0.9f * max(r, max(g, b)))
                // Highlights roll into gain smoothly; shadows/midtones stay neutral.
                val t = ((peak - 0.55f) / 0.43f).coerceIn(0f, 1f)
                val smooth = t * t * (3f - 2f * t)
                val q = (smooth * 255f).roundToInt().coerceIn(0, 255)
                out[i] = (0xFF shl 24) or (q shl 16) or (q shl 8) or q
            }
            return Bitmap.createBitmap(out, gw, gh, Bitmap.Config.ARGB_8888)
        }
    }
}
