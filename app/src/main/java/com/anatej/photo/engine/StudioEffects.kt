package com.anatej.photo.engine

import androidx.core.graphics.createBitmap
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.anatej.photo.model.StudioRecipe
import com.anatej.photo.model.Wheel
import kotlin.math.*

object StudioEffects {
    // Feathered brush coverage at a bounded resolution, independent of export size.
    private fun mask(w: Int, h: Int, recipe: StudioRecipe): Bitmap? {
        if (recipe.dabs.isEmpty() || recipe.brush == 0f) return null
        val f = min(1f, 1536f / max(w,h))
        val bitmap = createBitmap(max(1,(w*f).roundToInt()), max(1,(h*f).roundToInt()), Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (dab in recipe.dabs) {
            val x = dab.x * bitmap.width
            val y = dab.y * bitmap.height
            val r = max(1f, dab.radius * min(bitmap.width, bitmap.height))
            p.shader = android.graphics.RadialGradient(x,y,r, -1,0,android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(x,y,r,p)
        }
        return bitmap
    }

    fun apply(bitmap: Bitmap, recipe: StudioRecipe): Bitmap {
        if (recipe.isNeutral) return bitmap
        val w = bitmap.width
        val h = bitmap.height
        val out = createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val coverage = mask(w,h,recipe)
        val row = IntArray(w)
        val alpha = IntArray(coverage?.width ?: 1)
        val theta = Math.toRadians(recipe.angle.toDouble())
        val dx = sin(theta).toFloat()
        val dy = cos(theta).toFloat()
        val gains = FloatArray(2049) { 2.0.pow((it-1024)/256.0).toFloat() }
        fun Wheel.channel(k: Int) = when(k) {
            0 -> x
            1 -> -.5f*x - .8660254f*y
            else -> -.5f*x + .8660254f*y
        }
        val tints = Array(3) { k -> FloatArray(256) { i ->
            val v = i / 255f
            72f * (recipe.shadows.channel(k)*(1-v)*(1-v) +
                recipe.mids.channel(k)*4*v*(1-v) + recipe.highlights.channel(k)*v*v)
        } }
        // Sample the radial remap from a single source array rather than calling JNI per pixel.
        val pixels = if (recipe.distortion == 0f) null else IntArray(w*h).also {
            bitmap.getPixels(it,0,w,0,0,w,h)
        }
        for (y in 0 until h) {
            if (pixels == null) bitmap.getPixels(row,0,w,0,y,w,1)
            coverage?.getPixels(alpha,0,alpha.size,0,y*coverage.height/h,alpha.size,1)
            val ny = (y+.5f)/h - .5f
            for (x in 0 until w) {
                val nx = (x+.5f)/w - .5f
                val color = if (pixels == null) row[x] else {
                    val k = recipe.distortion
                    val scale = (1 + 2*k*(nx*nx+ny*ny)) / (1 + max(0f,k))
                    val u = ((nx*scale+.5f)*w-.5f).coerceIn(0f,w-1f)
                    val v = ((ny*scale+.5f)*h-.5f).coerceIn(0f,h-1f)
                    val a = v.toInt()*w+u.toInt()
                    val b = min(h-1,v.toInt()+1)*w+u.toInt()
                    val d = if (u.toInt() == w-1) 0 else 1
                    val fx = u-u.toInt()
                    val fy = v-v.toInt()
                    fun interp(shift: Int): Int {
                        fun component(index: Int) = pixels[index] ushr shift and 255
                        return (((1-fx)*component(a)+fx*component(a+d))*(1-fy) +
                            ((1-fx)*component(b)+fx*component(b+d))*fy).roundToInt()
                    }
                    (255 shl 24) or (interp(16) shl 16) or (interp(8) shl 8) or interp(0)
                }
                val grad = (.5f + 2*(nx*dx+ny*dy+.5f-recipe.center)).coerceIn(0f,1f)
                val ev = recipe.gradient*grad + recipe.brush*(alpha[x*alpha.size/w] ushr 24)/255f
                val gain = gains[(1024+ev*256).roundToInt().coerceIn(0,2048)]
                val r = color ushr 16 and 255
                val g = color ushr 8 and 255
                val b = color and 255
                val l = (54*r+183*g+19*b) shr 8
                fun channel(v: Int, k: Int) = ((v+tints[k][l])*gain).roundToInt().coerceIn(0,255)
                row[x] = (color and -0x1000000) or (channel(r,0) shl 16) or (channel(g,1) shl 8) or channel(b,2)
            }
            out.setPixels(row,0,w,0,y,w,1)
        }
        coverage?.recycle()
        return out
    }

    fun frame(bitmap: Bitmap, recipe: StudioRecipe): Bitmap {
        if (recipe.border <= 0f) return bitmap
        val result = bitmap.copy(Bitmap.Config.ARGB_8888,true)
        val p = Paint().apply {
            color = recipe.paper
            style = Paint.Style.STROKE
            strokeWidth = 2*recipe.border*min(result.width,result.height)
        }
        Canvas(result).drawRect(0f,0f,result.width.toFloat(),result.height.toFloat(),p)
        return result
    }
}
