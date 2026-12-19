package com.anatej.photo.data

import android.content.Context
import com.anatej.photo.model.StudioRecipe
import com.anatej.photo.model.Lut3D
import com.anatej.photo.model.Adjustments
import com.anatej.photo.model.CropRect
import com.anatej.photo.model.CustomPreset
import com.anatej.photo.model.HslSettings
import com.anatej.photo.model.LightStyle
import com.anatej.photo.model.Looks
import com.anatej.photo.model.PortraitLight
import com.anatej.photo.model.SquareBgStyle
import com.anatej.photo.model.ToneCurve
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Persists custom presets and the in-progress editing session locally as JSON. */
class ProjectStore(context: Context) {

    private val dir = context.applicationContext.filesDir
    private val presetsFile = File(dir, "presets.json")
    private val sessionFile = File(dir, "session.json")

    data class SavedSession(
        val uri: String,
        val photoName: String,
        val adjustments: Adjustments,
        val lookId: String,
        val lookStrength: Float,
        val light: PortraitLight,
        val crop: CropRect,
        val squarePic: Boolean,
        val squareBlur: Float,
        val squareBgStyle: SquareBgStyle,
        val orientation: Int,
        val curve: ToneCurve,
        val hsl: HslSettings,
        val lutName: String?,
        val lutStrength: Float,
        val hasLut: Boolean,
        val studio: StudioRecipe = StudioRecipe(),
        val lutKey: String? = null
    )

    fun loadPresets(): List<CustomPreset> = runCatching {
        if (!presetsFile.exists()) return emptyList()
        val arr = JSONArray(presetsFile.readText())
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    CustomPreset(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        studio = StudioRecipe.decode(o.optString("studio")),
                        adjustments = adjustmentsFromJson(o.optJSONObject("adjustments")),
                        lookId = o.optString("lookId", Looks.Original.id),
                        lookStrength = o.optDouble("lookStrength", 1.0).toFloat(),
                        light = lightFromJson(o.optJSONObject("light")),
                        curve = ToneCurve(o.optJSONArray("curve")?.let { ca ->
                            List(ca.length()) { ca.getDouble(it).toFloat() }.takeIf { it.size == 5 }
                        } ?: ToneCurve.Identity.points),
                        hsl = hslFromJson(o.optJSONObject("hsl"))
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    fun savePresets(presets: List<CustomPreset>) {
        runCatching {
            val arr = JSONArray()
            for (p in presets) {
                arr.put(
                    JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("studio", p.studio.encode())
                        put("adjustments", adjustmentsJson(p.adjustments))
                        put("lookId", p.lookId)
                        put("lookStrength", p.lookStrength.toDouble())
                        put("light", lightJson(p.light))
                        put("curve", JSONArray(p.curve.points.map { it.toDouble() }))
                        put("hsl", hslJson(p.hsl))
                    }
                )
            }
            presetsFile.writeText(arr.toString())
        }
    }

    fun loadSession(): SavedSession? = read(sessionFile)

    private fun read(sessionFile: File): SavedSession? = runCatching {
        if (!sessionFile.exists()) return null
        val o = JSONObject(sessionFile.readText())
        val uri = o.optString("uri")
        if (uri.isBlank()) return null
        SavedSession(
            uri = uri,
            photoName = o.optString("photoName", "Saved photo"),
            adjustments = adjustmentsFromJson(o.optJSONObject("adjustments")),
            lookId = o.optString("lookId", Looks.Original.id),
            lookStrength = o.optDouble("lookStrength", 1.0).toFloat(),
            light = lightFromJson(o.optJSONObject("light")),
            crop = cropFromJson(o.optJSONObject("crop")),
            squarePic = o.optBoolean("squarePic", false),
            squareBlur = o.optDouble("squareBlur", 0.75).toFloat(),
            squareBgStyle = runCatching { SquareBgStyle.valueOf(o.optString("squareBgStyle")) }
                .getOrDefault(SquareBgStyle.Blur),
            orientation = o.optInt("orientation", 0),
            curve = ToneCurve(o.optJSONArray("curve")?.let { ca ->
                List(ca.length()) { ca.getDouble(it).toFloat() }.takeIf { it.size == 5 }
            } ?: ToneCurve.Identity.points),
            hsl = hslFromJson(o.optJSONObject("hsl")),
            lutName = o.optString("lutName").takeIf { it.isNotBlank() && it != "null" },
            lutStrength = o.optDouble("lutStrength", 1.0).toFloat(),
            lutKey = o.optString("lutKey").takeIf { it.isNotBlank() },
            hasLut = o.optBoolean("hasLut", false),
            studio = runCatching { StudioRecipe.decode(o.optString("studio")) }.getOrDefault(StudioRecipe())
        )
    }.getOrNull()

    fun saveSession(s: SavedSession) {
        write(project(s.uri), s)
        write(sessionFile, s)
    }

    private fun write(sessionFile: File, s: SavedSession) {
        runCatching {
            val o = JSONObject().apply {
                put("uri", s.uri)
                put("studio", s.studio.encode())
                put("photoName", s.photoName)
                put("adjustments", adjustmentsJson(s.adjustments))
                put("lookId", s.lookId)
                put("lookStrength", s.lookStrength.toDouble())
                put("light", lightJson(s.light))
                put("crop", cropJson(s.crop))
                put("squarePic", s.squarePic)
                put("squareBlur", s.squareBlur.toDouble())
                put("squareBgStyle", s.squareBgStyle.name)
                put("orientation", s.orientation)
                put("curve", JSONArray(s.curve.points.map { it.toDouble() }))
                put("hsl", hslJson(s.hsl))
                put("lutName", s.lutName ?: JSONObject.NULL)
                put("lutStrength", s.lutStrength.toDouble())
                put("hasLut", s.hasLut)
                put("lutKey", s.lutKey)
            }
            val atomic = android.util.AtomicFile(sessionFile)
            val stream = atomic.startWrite()
            try {
                stream.write(o.toString().toByteArray())
                atomic.finishWrite(stream)
            } catch (error: Exception) {
                atomic.failWrite(stream)
                throw error
            }
        }
    }

    private val drafts = File(dir, "drafts").apply { mkdirs() }
    private fun key(uri: String) = java.util.UUID.nameUUIDFromBytes(uri.toByteArray()).toString()
    private fun project(uri: String) = File(drafts, key(uri) + ".json")
    fun find(uri: String) = read(project(uri))
    fun projects() = drafts.listFiles().orEmpty().filter { it.extension == "json" }
        .sortedByDescending { it.lastModified() }.mapNotNull(::read)
    private fun versionsDir(uri: String) = File(drafts, key(uri)).apply { mkdirs() }
    fun saveVersion(s: SavedSession, name: String) {
        val safe = android.util.Base64.encodeToString(name.toByteArray(), 11)
        write(File(versionsDir(s.uri), "${System.currentTimeMillis()}-$safe.json"), s)
    }
    fun versions(uri: String) = versionsDir(uri).listFiles().orEmpty().filter { it.extension == "json" }
        .sortedByDescending { it.lastModified() }.mapNotNull { file ->
            val session = read(file) ?: return@mapNotNull null
            val name = String(android.util.Base64.decode(file.nameWithoutExtension.substringAfter('-'), 11))
            name to session
        }
    private var cachedLut: Lut3D? = null
    private var cachedKey: String? = null

    fun cacheLut(lut: Lut3D?): String? {
        if (lut == null) return null
        if (lut === cachedLut) return cachedKey
        return runCatching {
            val bytes = java.nio.ByteBuffer.allocate(lut.data.size * 4)
            bytes.asFloatBuffer().put(lut.data)
            val id = java.util.UUID.nameUUIDFromBytes(bytes.array()).toString()
            val file = File(drafts, "$id.lut")
            if (!file.exists()) file.outputStream().buffered().use { it.write(bytes.array()) }
            cachedLut = lut
            cachedKey = id
            id
        }.getOrNull()
    }

    fun loadLut(session: SavedSession): Lut3D? {
        val id = session.lutKey ?: return null
        if (id == cachedKey) return cachedLut
        return runCatching {
            val file = File(drafts, "${java.util.UUID.fromString(id)}.lut")
            val buffer = java.nio.ByteBuffer.wrap(file.readBytes()).asFloatBuffer()
            val size = Math.round(Math.cbrt(buffer.remaining() / 3.0)).toInt()
            Lut3D(session.lutName ?: "Saved LUT", size, FloatArray(buffer.remaining()).also { buffer.get(it) })
        }.getOrNull()
    }
    fun clearSession(uri: String) {
        project(uri).delete()
        if (loadSession()?.uri != uri) return
        runCatching { sessionFile.delete() }
    }

    private fun adjustmentsJson(a: Adjustments) = JSONObject().apply {
        put("exposure", a.exposure.toDouble()); put("contrast", a.contrast.toDouble())
        put("highlights", a.highlights.toDouble()); put("shadows", a.shadows.toDouble())
        put("whites", a.whites.toDouble()); put("blacks", a.blacks.toDouble())
        put("saturation", a.saturation.toDouble()); put("warmth", a.warmth.toDouble())
        put("fade", a.fade.toDouble()); put("vignette", a.vignette.toDouble())
        put("grain", a.grain.toDouble()); put("sharpness", a.sharpness.toDouble())
        put("bloom", a.bloom.toDouble()); put("halation", a.halation.toDouble())
        put("shadowTint", a.shadowTint.toDouble()); put("highlightTint", a.highlightTint.toDouble())
        put("tint", a.tint.toDouble()); put("skinSmooth", a.skinSmooth.toDouble())
        put("backgroundDim", a.backgroundDim.toDouble())
    }

    private fun adjustmentsFromJson(o: JSONObject?) = if (o == null) Adjustments.Neutral else Adjustments(
        exposure = o.optDouble("exposure", 0.0).toFloat(),
        contrast = o.optDouble("contrast", 0.0).toFloat(),
        highlights = o.optDouble("highlights", 0.0).toFloat(),
        shadows = o.optDouble("shadows", 0.0).toFloat(),
        whites = o.optDouble("whites", 0.0).toFloat(),
        blacks = o.optDouble("blacks", 0.0).toFloat(),
        saturation = o.optDouble("saturation", 0.0).toFloat(),
        warmth = o.optDouble("warmth", 0.0).toFloat(),
        fade = o.optDouble("fade", 0.0).toFloat(),
        vignette = o.optDouble("vignette", 0.0).toFloat(),
        grain = o.optDouble("grain", 0.0).toFloat(),
        sharpness = o.optDouble("sharpness", 0.0).toFloat(),
        bloom = o.optDouble("bloom", 0.0).toFloat(),
        halation = o.optDouble("halation", 0.0).toFloat(),
        shadowTint = o.optDouble("shadowTint", 0.0).toFloat(),
        highlightTint = o.optDouble("highlightTint", 0.0).toFloat(),
        tint = o.optDouble("tint", 0.0).toFloat(),
        skinSmooth = o.optDouble("skinSmooth", 0.0).toFloat(),
        backgroundDim = o.optDouble("backgroundDim", 0.0).toFloat()
    )

    private fun lightJson(l: PortraitLight) = JSONObject().apply {
        put("enabled", l.enabled); put("x", l.x.toDouble()); put("y", l.y.toDouble())
        put("intensity", l.intensity.toDouble()); put("radius", l.radius.toDouble())
        put("warmth", l.warmth.toDouble()); put("subjectOnly", l.subjectOnly)
        put("azimuth", l.azimuth.toDouble()); put("elevation", l.elevation.toDouble())
        put("softness", l.softness.toDouble()); put("fill", l.fill.toDouble())
        put("spill", l.spill.toDouble()); put("style", l.style.name)
    }

    private fun lightFromJson(o: JSONObject?) = if (o == null) PortraitLight() else PortraitLight(
        enabled = o.optBoolean("enabled", false),
        x = o.optDouble("x", 0.5).toFloat(),
        y = o.optDouble("y", 0.38).toFloat(),
        intensity = o.optDouble("intensity", 42.0).toFloat(),
        radius = o.optDouble("radius", 0.6).toFloat(),
        warmth = o.optDouble("warmth", 0.30).toFloat(),
        subjectOnly = o.optBoolean("subjectOnly", true),
        azimuth = o.optDouble("azimuth", 30.0).toFloat(),
        elevation = o.optDouble("elevation", 35.0).toFloat(),
        softness = o.optDouble("softness", 0.5).toFloat(),
        fill = o.optDouble("fill", 0.22).toFloat(),
        spill = o.optDouble("spill", 0.05).toFloat(),
        style = runCatching { LightStyle.valueOf(o.optString("style")) }.getOrDefault(LightStyle.Flashlight)
    )

    private fun cropJson(c: CropRect) = JSONObject().apply {
        put("left", c.left.toDouble()); put("top", c.top.toDouble())
        put("right", c.right.toDouble()); put("bottom", c.bottom.toDouble())
        put("aspectLock", c.aspectLock.toDouble()); put("straighten", c.straighten.toDouble())
    }

    private fun cropFromJson(o: JSONObject?) = if (o == null) CropRect.Full else CropRect(
        left = o.optDouble("left", 0.0).toFloat(),
        top = o.optDouble("top", 0.0).toFloat(),
        right = o.optDouble("right", 1.0).toFloat(),
        bottom = o.optDouble("bottom", 1.0).toFloat(),
        aspectLock = o.optDouble("aspectLock", 0.0).toFloat(),
        straighten = o.optDouble("straighten", 0.0).toFloat()
    )

    private fun hslJson(h: HslSettings) = JSONObject().apply {
        put("hue", JSONArray(h.hue.map { it.toDouble() }))
        put("saturation", JSONArray(h.saturation.map { it.toDouble() }))
        put("luminance", JSONArray(h.luminance.map { it.toDouble() }))
    }

    private fun hslFromJson(o: JSONObject?): HslSettings {
        if (o == null) return HslSettings()
        fun list(key: String): List<Float> {
            val a = o.optJSONArray(key) ?: return List(8) { 0f }
            val out = MutableList(8) { 0f }
            for (i in 0 until minOf(8, a.length())) out[i] = a.getDouble(i).toFloat()
            return out
        }
        return HslSettings(hue = list("hue"), saturation = list("saturation"), luminance = list("luminance"))
    }
}
