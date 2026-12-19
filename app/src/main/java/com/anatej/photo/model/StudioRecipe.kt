package com.anatej.photo.model

import org.json.JSONArray
import org.json.JSONObject

data class Wheel(val x: Float = 0f, val y: Float = 0f)
data class Dab(val x: Float, val y: Float, val radius: Float)

data class StudioRecipe(
    val shadows: Wheel = Wheel(),
    val mids: Wheel = Wheel(),
    val highlights: Wheel = Wheel(),
    val distortion: Float = 0f,
    val gradient: Float = 0f,
    val angle: Float = 0f,
    val center: Float = .5f,
    val brush: Float = 0f,
    val dabs: List<Dab> = emptyList(),
    val border: Float = 0f,
    val paper: Int = 0xfffaf6eb.toInt()
) {
    val isNeutral get() = shadows == Wheel() && mids == Wheel() && highlights == Wheel() &&
        distortion == 0f && gradient == 0f && (brush == 0f || dabs.isEmpty()) && border == 0f

    fun encode(): String = JSONObject().apply {
        put("wheels", JSONArray(listOf(shadows.x, shadows.y, mids.x, mids.y, highlights.x, highlights.y)))
        put("lens", distortion); put("gradient", gradient); put("angle", angle); put("center", center)
        put("brush", brush); put("border", border); put("paper", paper)
        put("dabs", JSONArray(dabs.map { JSONArray(listOf(it.x, it.y, it.radius)) }))
    }.toString()

    companion object {
        fun decode(value: String): StudioRecipe = runCatching {
            val json = JSONObject(value)
            val wheels = json.getJSONArray("wheels")
            fun wheel(i: Int) = Wheel(wheels.getDouble(i).toFloat(), wheels.getDouble(i + 1).toFloat())
            fun number(key: String) = json.getDouble(key).toFloat()
            val points = json.getJSONArray("dabs")
            StudioRecipe(wheel(0), wheel(2), wheel(4), number("lens"), number("gradient"),
                number("angle"), number("center"), number("brush"),
                List(points.length()) { i ->
                    val p = points.getJSONArray(i)
                    Dab(p.getDouble(0).toFloat(), p.getDouble(1).toFloat(), p.getDouble(2).toFloat())
                }, number("border"), json.getInt("paper"))
        }.getOrDefault(StudioRecipe())
    }
}
