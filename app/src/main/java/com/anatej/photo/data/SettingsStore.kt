package com.anatej.photo.data

import android.content.Context

/** Small local preference store. No sync, no accounts, no network. */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("anatej.settings", Context.MODE_PRIVATE)

    var scanOnImport: Boolean
        get() = prefs.getBoolean(KEY_SCAN_ON_IMPORT, true)
        set(value) = prefs.edit().putBoolean(KEY_SCAN_ON_IMPORT, value).apply()

    var subjectMasking: Boolean
        get() = prefs.getBoolean(KEY_SUBJECT_MASK, true)
        set(value) = prefs.edit().putBoolean(KEY_SUBJECT_MASK, value).apply()

    var autoRescueStrength: Float
        get() = prefs.getFloat(KEY_RESCUE, 1f).coerceIn(0.3f, 2f)
        set(value) = prefs.edit().putFloat(KEY_RESCUE, value.coerceIn(0.3f, 2f)).apply()

    var exportQuality: Int
        get() = prefs.getInt(KEY_EXPORT_QUALITY, 95).coerceIn(70, 100)
        set(value) = prefs.edit().putInt(KEY_EXPORT_QUALITY, value.coerceIn(70, 100)).apply()

    var preserveExif: Boolean
        get() = prefs.getBoolean(KEY_PRESERVE_EXIF, true)
        set(value) = prefs.edit().putBoolean(KEY_PRESERVE_EXIF, value).apply()

    var exportFormat: String
        get() = prefs.getString(KEY_EXPORT_FORMAT, "JPEG") ?: "JPEG"
        set(value) = prefs.edit().putString(KEY_EXPORT_FORMAT, when (value) { "PNG" -> "PNG"; "UltraHDR" -> "UltraHDR"; else -> "JPEG" }).apply()

    var exportMaxDim: Int
        get() = prefs.getInt(KEY_EXPORT_MAX_DIM, 3000).coerceIn(1080, 4096)
        set(value) = prefs.edit().putInt(KEY_EXPORT_MAX_DIM, value.coerceIn(1080, 4096)).apply()

    var watermarkEnabled: Boolean
        get() = prefs.getBoolean(KEY_WATERMARK_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_WATERMARK_ENABLED, value).apply()

    var watermarkText: String
        get() = prefs.getString(KEY_WATERMARK_TEXT, "") ?: ""
        set(value) = prefs.edit().putString(KEY_WATERMARK_TEXT, value.take(48)).apply()

    var favouriteLooks: Set<String>
        get() = prefs.getStringSet(KEY_FAVOURITE_LOOKS, emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_FAVOURITE_LOOKS, HashSet(value)).apply()

    var favouriteLuts: Set<String>
        get() = prefs.getStringSet(KEY_FAVOURITE_LUTS, emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_FAVOURITE_LUTS, HashSet(value)).apply()

    fun restoreDefaults() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_SCAN_ON_IMPORT = "scan_on_import"
        const val KEY_SUBJECT_MASK = "subject_masking"
        const val KEY_EXPORT_QUALITY = "export_quality"
        const val KEY_RESCUE = "auto_rescue_strength"
        const val KEY_PRESERVE_EXIF = "preserve_exif"
        const val KEY_FAVOURITE_LOOKS = "favourite_looks"
        const val KEY_FAVOURITE_LUTS = "favourite_luts"
        const val KEY_EXPORT_FORMAT = "export_format"
        const val KEY_EXPORT_MAX_DIM = "export_max_dim"
        const val KEY_WATERMARK_ENABLED = "watermark_enabled"
        const val KEY_WATERMARK_TEXT = "watermark_text"
    }
}
