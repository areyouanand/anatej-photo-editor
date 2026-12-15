package com.anatej.photo.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import android.os.Build
import android.util.Log
import com.anatej.photo.model.Lut3D

/**
 * AGSL GPU 3D LUT sampler (Android 13+). Packs a Lut3D into a 2D atlas and samples it
 * trilinearly in a RuntimeShader, combining the live colour matrix in the same pass so
 * LUT strength and tone sliders update without re-baking the preview base on the CPU.
 * Devices below API 33 fall back to the CPU bake path in EditorViewModel.
 */
object GpuLut {

    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= 33

    private const val SHADER_SRC = """
uniform shader image;
uniform shader lut;
uniform float lutSize;
uniform float strength;
uniform float4 dst;
uniform float4 src;
uniform float4 rCoeff;
uniform float rOff;
uniform float4 gCoeff;
uniform float gOff;
uniform float4 bCoeff;
uniform float bOff;

half3 sampleLut(float3 c) {
    float maxI = lutSize - 1.0;
    float3 f = clamp(c, 0.0, 1.0) * maxI;
    float r0 = floor(f.r);
    float g0 = floor(f.g);
    float b0 = floor(f.b);
    float r1 = min(r0 + 1.0, maxI);
    float g1 = min(g0 + 1.0, maxI);
    float b1 = min(b0 + 1.0, maxI);
    float fr = f.r - r0;
    float fg = f.g - g0;
    float fb = f.b - b0;
    half3 c000 = half3(lut.eval(float2(b0 * lutSize + r0 + 0.5, g0 + 0.5)).rgb);
    half3 c100 = half3(lut.eval(float2(b0 * lutSize + r1 + 0.5, g0 + 0.5)).rgb);
    half3 c010 = half3(lut.eval(float2(b0 * lutSize + r0 + 0.5, g1 + 0.5)).rgb);
    half3 c110 = half3(lut.eval(float2(b0 * lutSize + r1 + 0.5, g1 + 0.5)).rgb);
    half3 c001 = half3(lut.eval(float2(b1 * lutSize + r0 + 0.5, g0 + 0.5)).rgb);
    half3 c101 = half3(lut.eval(float2(b1 * lutSize + r1 + 0.5, g0 + 0.5)).rgb);
    half3 c011 = half3(lut.eval(float2(b1 * lutSize + r0 + 0.5, g1 + 0.5)).rgb);
    half3 c111 = half3(lut.eval(float2(b1 * lutSize + r1 + 0.5, g1 + 0.5)).rgb);
    half3 c00 = mix(c000, c100, fr);
    half3 c10 = mix(c010, c110, fr);
    half3 c01 = mix(c001, c101, fr);
    half3 c11 = mix(c011, c111, fr);
    half3 c0 = mix(c00, c10, fg);
    half3 c1 = mix(c01, c11, fg);
    return mix(c0, c1, fb);
}

half4 main(float2 p) {
    float2 span = max(dst.zw - dst.xy, float2(1.0, 1.0));
    float2 t = clamp((p - dst.xy) / span, 0.0, 1.0);
    float2 sp = src.xy + t * (src.zw - src.xy);
    half4 base = image.eval(sp);
    half3 rgb = half3(base.r, base.g, base.b);
    half3 graded = mix(rgb, sampleLut(float3(rgb.r, rgb.g, rgb.b)), strength);
    float3 g3 = float3(graded.r, graded.g, graded.b);
    float rr = rCoeff.x * g3.r + rCoeff.y * g3.g + rCoeff.z * g3.b + rCoeff.w * base.a + rOff;
    float gg = gCoeff.x * g3.r + gCoeff.y * g3.g + gCoeff.z * g3.b + gCoeff.w * base.a + gOff;
    float bb = bCoeff.x * g3.r + bCoeff.y * g3.g + bCoeff.z * g3.b + bCoeff.w * base.a + bOff;
    return half4(clamp(rr, 0.0, 1.0), clamp(gg, 0.0, 1.0), clamp(bb, 0.0, 1.0), base.a);
}
"""

    fun buildAtlas(lut: Lut3D): Bitmap? {
        if (!isSupported) return null
        return runCatching {
            val size = lut.size
            val width = size * size
            val pixels = IntArray(width * size)
            val data = lut.data
            for (b in 0 until size) {
                for (g in 0 until size) {
                    for (r in 0 until size) {
                        val idx = ((b * size + g) * size + r) * 3
                        val rv = (data[idx].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                        val gv = (data[idx + 1].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                        val bv = (data[idx + 2].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                        pixels[g * width + b * size + r] = (0xFF shl 24) or (rv shl 16) or (gv shl 8) or bv
                    }
                }
            }
            Bitmap.createBitmap(pixels, width, size, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    @RequiresApi(33)
    class Renderer(source: Bitmap, atlas: Bitmap, lutSize: Int) {
        private val shader: RuntimeShader?
        private val paint: Paint
        val active: Boolean

        init {
            val runtime = runCatching { RuntimeShader(SHADER_SRC) }.getOrNull()
            val imageShader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val lutShader = BitmapShader(atlas, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            var ok = false
            if (runtime != null) {
                ok = runCatching {
                    runtime.setInputShader("image", imageShader)
                    runtime.setInputShader("lut", lutShader)
                    runtime.setFloatUniform("lutSize", lutSize.toFloat())
                }.isSuccess
            }
            if (ok) {
                shader = runtime
                paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    isFilterBitmap = true
                    this.shader = runtime
                }
                Log.d("AnatejGpuLut", "RuntimeShader LUT ready (size=" + lutSize + ")")
            } else {
                shader = null
                paint = Paint()
                Log.w("AnatejGpuLut", "AGSL LUT unavailable; draw skipped")
            }
            active = ok
        }

        fun draw(
            canvas: Canvas,
            matrix: FloatArray,
            dst: RectF,
            srcWidth: Int,
            srcHeight: Int,
            strength: Float
        ) {
            val s = shader ?: return
            s.setFloatUniform("strength", strength.coerceIn(0f, 1f))
            s.setFloatUniform("dst", floatArrayOf(dst.left, dst.top, dst.right, dst.bottom))
            s.setFloatUniform("src", floatArrayOf(0f, 0f, srcWidth.toFloat(), srcHeight.toFloat()))
            s.setFloatUniform("rCoeff", floatArrayOf(matrix[0], matrix[1], matrix[2], matrix[3]))
            s.setFloatUniform("rOff", matrix[4] / 255f)
            s.setFloatUniform("gCoeff", floatArrayOf(matrix[5], matrix[6], matrix[7], matrix[8]))
            s.setFloatUniform("gOff", matrix[9] / 255f)
            s.setFloatUniform("bCoeff", floatArrayOf(matrix[10], matrix[11], matrix[12], matrix[13]))
            s.setFloatUniform("bOff", matrix[14] / 255f)
            canvas.drawRect(dst, paint)
        }
    }
}
