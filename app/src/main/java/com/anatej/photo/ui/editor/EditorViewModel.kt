package com.anatej.photo.ui.editor

import androidx.core.net.toUri
import androidx.core.graphics.scale
import androidx.core.graphics.createBitmap
import android.app.Application
import com.anatej.photo.model.StudioRecipe
import android.util.Size
import com.anatej.photo.engine.StudioEffects
import kotlinx.coroutines.CancellationException
import android.content.Intent
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anatej.photo.data.ProjectStore
import com.anatej.photo.data.SettingsStore
import com.anatej.photo.engine.CubeLutParser
import com.anatej.photo.engine.DepthEstimator
import com.anatej.photo.engine.PhotoAnalyzer
import com.anatej.photo.engine.PhotoRenderer
import com.anatej.photo.engine.RelightMap
import com.anatej.photo.engine.SubjectSegmenter
import com.anatej.photo.engine.UltraHdr
import com.anatej.photo.model.Adjustments
import com.anatej.photo.model.CropRect
import com.anatej.photo.model.CustomPreset
import com.anatej.photo.model.HslSettings
import com.anatej.photo.model.EditorUiState
import com.anatej.photo.model.Look
import com.anatej.photo.model.Looks
import com.anatej.photo.model.Lut3D
import com.anatej.photo.model.LutFileEntry
import com.anatej.photo.model.PhotoAnalysis
import com.anatej.photo.model.PortraitLight
import com.anatej.photo.model.SquareBgStyle
import com.anatej.photo.model.ToneCurve
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsStore(application)
    private val projectStore = ProjectStore(application)
    private var currentUriString: String? = null

    private val _state = MutableStateFlow(
        EditorUiState(
            autoRescueStrength = settingsStore.autoRescueStrength,
            favouriteLooks = settingsStore.favouriteLooks,
            favouriteLuts = settingsStore.favouriteLuts
        )
    )
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private val resolver = application.contentResolver
    private val filesDir = application.filesDir
    private val cacheDir = application.cacheDir
    private val packageName = application.packageName
    private val segmenter = SubjectSegmenter()
    private val depthEstimator = DepthEstimator(application)
    private var importedSize: Size? = null
    fun originalSize(): Size? = importedSize?.let {
        if (orientation and 1 == 0) it else Size(it.height, it.width)
    }
    private var sourceExif: Map<String, String> = emptyMap()

    // Untouched decoded photo and its mask/analysis. Orientation is kept as edit state
    // so rotate/flip participate in undo and never accumulate resampling loss.
    private var baseSource: Bitmap? = null
    private var baseMask: Bitmap? = null
    private var baseAnalysis: PhotoAnalysis? = null
    private var orientation: Int = 0 // bits 0..1 rotation steps CW, bit 2 horizontal mirror
    private var depthMap: DepthEstimator.DepthMap? = null

    private val undoStack = ArrayDeque<EditSnapshot>()
    private val redoStack = ArrayDeque<EditSnapshot>()
    private var lastHistoryKey: String? = null
    private var lastHistoryAt = 0L

    private var loadJob: Job? = null
    private var maskJob: Job? = null
    private var depthJob: Job? = null
    private var lutJob: Job? = null
    private var overlayJob: Job? = null
    private var blurJob: Job? = null
    private var squareJob: Job? = null
    private var lutThumbJob: Job? = null
    private var thumbJob: Job? = null
    private var sessionJob: Job? = null

    private var lutThumbGeneration = 0
    private var previewGeneration = 0
    private var overlayGeneration = 0
    private var blurGeneration = 0
    private var squareGeneration = 0
    private var normalGeneration = 0
    private var sourceGeneration = 0
    private var thumbGeneration = 0

    init {
        val presets = projectStore.loadPresets()
        if (presets.isNotEmpty()) _state.update { it.copy(customPresets = presets) }
        val saved = projectStore.loadSession()
        if (saved != null) {
            _state.update { it.copy(hasSavedSession = true, savedSessionName = saved.photoName) }
        }
        loadPersistedLut()
        refreshSavedLuts()
    }

    // ---------------------------------------------------------------- loading

    fun loadPhoto(uri: Uri, scan: Boolean = true, subjectMasking: Boolean = true) {
        openPhoto(uri, scan, subjectMasking, projectStore.find(uri.toString()))
    }

    fun resumeSession() {
        val saved = projectStore.loadSession() ?: return
        val uri = runCatching { saved.uri.toUri() }.getOrNull() ?: return
        openPhoto(uri, true, true, saved)
    }

    private fun openPhoto(
        uri: Uri,
        scan: Boolean,
        subjectMasking: Boolean,
        restore: ProjectStore.SavedSession?
    ) {
        flushDraft()
        loadJob?.cancel()
        maskJob?.cancel()
        depthJob?.cancel()
        lutJob?.cancel()
        overlayJob?.cancel()
        blurJob?.cancel()
        squareJob?.cancel()
        lutThumbJob?.cancel()
        thumbJob?.cancel()
        depthMap = null
        undoStack.clear()
        redoStack.clear()
        lastHistoryKey = null
        sourceGeneration++
        orientation = 0
        currentUriString = uri.toString()
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        loadJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = true,
                    error = null,
                    source = null,
                    analysis = null,
                    thumbs = emptyMap(),
                    subjectMask = null,
                    relightNormals = null,
                    relightOverlay = null,
                    relightShadow = null,
                    bloomOverlay = null,
                    squareBg = null,
                    maskScanning = false,
                    lutPreview = null,
                    lutThumbs = emptyMap(),
                    compare = false,
                    compareSplit = false,
                    saving = false,
                    sharing = false,
                    canUndo = false,
                    canRedo = false,
                    unsavedChanges = false
                )
            }

            val loaded = runCatching { withContext(Dispatchers.IO) { decode(uri) } }
            loaded.onFailure { error ->
                if (error is CancellationException) throw error
                if (!kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]!!.isActive) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        error = error.message ?: "That file could not be opened.",
                        hasSavedSession = if (restore != null) false else it.hasSavedSession,
                        savedSessionName = if (restore != null) null else it.savedSessionName
                    )
                }
            }
            val photo = loaded.getOrNull() ?: return@launch
            baseSource = photo.bitmap
            baseMask = null
            baseAnalysis = null
            sourceExif = photo.exif
            importedSize = photo.originalSize

            val analysis = if (scan) {
                runCatching {
                    withContext(Dispatchers.Default) { PhotoAnalyzer.analyze(photo.bitmap) }
                }.getOrNull()
            } else null
            baseAnalysis = analysis

            if (restore != null) orientation = restore.orientation
            val startSource = if (orientation == 0) photo.bitmap else {
                withContext(Dispatchers.Default) { buildOriented(photo.bitmap, orientation) }
            }
            val startAnalysis = if (analysis == null) null else transformAnalysis(analysis, orientation)
            val restoredLut = if (restore?.lutKey != null) {
                withContext(Dispatchers.IO) { projectStore.loadLut(restore) }
            } else if (restore?.hasLut == true) {
                val file = File(File(filesDir, "luts"), "active.cube")
                if (file.exists()) runCatching { CubeLutParser.parse(file.readText(), restore.lutName ?: "Saved LUT") }.getOrNull() else null
            } else null

            if (restore != null) {
                val restoredLook = Looks.byId[restore.lookId] ?: Looks.Original
                _state.update {
                    it.copy(
                        source = startSource,
                        photoName = restore.photoName.ifBlank { photo.name },
                        analysis = startAnalysis,
                        adjustments = restore.adjustments,
                        studio = restore.studio,
                        look = restoredLook,
                        lookStrength = restore.lookStrength,
                        light = restore.light,
                        crop = restore.crop,
                        squarePic = restore.squarePic,
                        isTransformed = orientation != 0,
                        squareBlur = restore.squareBlur,
                        squareBgStyle = restore.squareBgStyle,
                        squareBg = null,
                        curve = restore.curve,
                        hsl = restore.hsl,
                        lut = restoredLut,
                        lutName = if (restoredLut != null) (restore.lutName ?: restoredLut.title) else null,
                        lutStrength = restore.lutStrength,
                        loading = false,
                        maskScanning = subjectMasking,
                        error = null,
                        unsavedChanges = false,
                        message = null
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        source = startSource,
                        photoName = photo.name,
                        analysis = startAnalysis,
                        studio = com.anatej.photo.model.StudioRecipe(),
                        lut = null, lutName = null, lutStrength = 1f,
                        adjustments = Adjustments.Neutral,
                        look = Looks.Original,
                        lookStrength = 1f,
                        light = PortraitLight(),
                        crop = CropRect.Full,
                        squarePic = false,
                        isTransformed = false,
                        squareBlur = 0.75f,
                        squareBgStyle = SquareBgStyle.Blur,
                        squareBg = null,
                        curve = ToneCurve.Identity,
                        hsl = HslSettings(),
                        loading = false,
                        maskScanning = subjectMasking,
                        error = null,
                        unsavedChanges = false,
                        message = null
                    )
                }
            }

            rebuildThumbs(startSource)
            scheduleLutPreview()
            scheduleRelightOverlay()
            scheduleBlurOverlay()
            scheduleSquareBg()
            scheduleLutThumbs()
            prepareNormals(startSource, null)
            estimateDepth(startSource)
            if (subjectMasking) segment(photo.bitmap)
            scheduleSessionSave()
        }
    }

    fun resumeProject(saved: ProjectStore.SavedSession) {
        openPhoto(saved.uri.toUri(), settingsStore.scanOnImport, settingsStore.subjectMasking, saved)
    }

    private fun scheduleSessionSave() {
        if (_state.value.source == null) return
        sessionJob?.cancel()
        sessionJob = viewModelScope.launch {
            delay(450)
            persistCurrent()
        }
    }

    fun flushDraft() {
        sessionJob?.cancel()
        persistCurrent()
    }

    private fun persistCurrent() {
        val session = currentSession() ?: return
        projectStore.saveSession(session)
        _state.update { it.copy(hasSavedSession = true, savedSessionName = session.photoName) }
    }

    fun currentSession(): ProjectStore.SavedSession? {
        val uri = currentUriString ?: return null
        val st = _state.value
        if (st.source == null) return null
        return ProjectStore.SavedSession(
                    uri = uri,
                    photoName = st.photoName,
                    adjustments = st.adjustments,
                    lookId = st.look.id,
                    lookStrength = st.lookStrength,
                    light = st.light,
                    crop = st.crop,
                    squarePic = st.squarePic,
                    squareBlur = st.squareBlur,
                    squareBgStyle = st.squareBgStyle,
                    orientation = orientation,
                    curve = st.curve,
                    hsl = st.hsl,
                    lutName = st.lutName,
                    lutStrength = st.lutStrength,
                    studio = st.studio,
                    lutKey = projectStore.cacheLut(st.lut),
                    hasLut = st.lut != null
                )
    }

    var copiedSession: ProjectStore.SavedSession? = null
    fun historyLabels() = undoStack.map { it.label }.reversed()
    fun pasteSession(s: ProjectStore.SavedSession) {
        record("paste", force = true, label = "Apply edits")
        applySnapshot(snapshot().copy(
            adjustments = s.adjustments, lookId = s.lookId, lookStrength = s.lookStrength,
            light = s.light, crop = s.crop, squarePic = s.squarePic, orientation = s.orientation,
            squareBlur = s.squareBlur, squareBgStyle = s.squareBgStyle,
            lut = projectStore.loadLut(s), lutName = s.lutName, lutStrength = s.lutStrength,
            curve = s.curve, hsl = s.hsl, studio = s.studio
        ))
    }
    private fun rebuildThumbs(source: Bitmap) {
        thumbJob?.cancel()
        val generation = ++thumbGeneration
        thumbJob = viewModelScope.launch(Dispatchers.Default) {
            // Reduce the source once, then deliver the first row without waiting for the full catalog.
            val ratio = minOf(1f, THUMB_DIM.toFloat() / max(source.width, source.height))
            val small = source.scale(
                (source.width * ratio).roundToInt().coerceAtLeast(1),
                (source.height * ratio).roundToInt().coerceAtLeast(1), true
            )
            try {
                val current = _state.value.look
                val series = if (current.id == Looks.Original.id) com.anatej.photo.model.LookSeries.Cinema else current.series
                val ordered = Looks.all.sortedBy { it.series != series }
                val thumbs = linkedMapOf<String, Bitmap>()
                for ((index, look) in ordered.withIndex()) {
                    kotlinx.coroutines.yield()
                    if (generation != thumbGeneration || _state.value.source !== source) return@launch
                    val preview = runCatching {
                        PhotoRenderer.render(
                            source = small, adjustments = Adjustments.Neutral,
                            look = look, lookStrength = 1f, light = PortraitLight(enabled = false),
                            maxDim = THUMB_DIM
                        )
                    }.getOrNull()
                    if (preview != null) thumbs[look.id] = preview
                    if (index == 1 || index % 6 == 5 || index == ordered.lastIndex) {
                        val ready = thumbs.toMap()
                        _state.update { state ->
                            if (generation == thumbGeneration && state.source === source) state.copy(thumbs = ready)
                            else state
                        }
                    }
                }
            } finally {
                if (small !== source) small.recycle()
            }
        }
    }

    fun rescan() {
        val source = _state.value.source ?: return
        viewModelScope.launch {
            _state.update { it.copy(message = "Scanning photo…") }
            val analysis = runCatching {
                withContext(Dispatchers.Default) { PhotoAnalyzer.analyze(source) }
            }.getOrNull()
            if (_state.value.source === source) {
                if (analysis != null) {
                    if (orientation == 0) {
                        baseAnalysis = analysis
                    } else {
                        val (bx, by) = inversePoint(analysis.subjectX, analysis.subjectY, orientation)
                        baseAnalysis = analysis.copy(subjectX = bx, subjectY = by)
                    }
                }
                _state.update {
                    it.copy(
                        analysis = analysis,
                        message = if (analysis != null) "Scan complete" else "Scan failed"
                    )
                }
            }
        }
    }

    private fun segment(base: Bitmap) {
        maskJob?.cancel()
        maskJob = viewModelScope.launch {
            val mask = runCatching { segmenter.segment(base) }.getOrNull()
            val current = _state.value.source
            if (baseSource === base && current != null) {
                baseMask = mask
                val orientedMask = if (mask != null && orientation != 0) {
                    withContext(Dispatchers.Default) { buildOriented(mask, orientation) }
                } else mask
                _state.update { it.copy(subjectMask = orientedMask, maskScanning = false) }
                scheduleLutPreview()
                prepareNormals(current, orientedMask)
            }
        }
    }

    private fun estimateDepth(source: Bitmap) {
        depthJob?.cancel()
        val gen = sourceGeneration
        depthJob = viewModelScope.launch {
            val depth = runCatching { depthEstimator.estimate(source) }.getOrNull()
            if (depth != null && gen == sourceGeneration && _state.value.source === source) {
                depthMap = depth
                prepareNormals(source, _state.value.subjectMask)
            }
        }
    }

    private fun prepareNormals(source: Bitmap, mask: Bitmap?) {
        val generation = ++normalGeneration
        val gen = sourceGeneration
        val depth = depthMap
        viewModelScope.launch {
            val normals = runCatching {
                withContext(Dispatchers.Default) {
                    if (depth != null) RelightMap.buildFromDepth(source, depth, mask)
                    else RelightMap.build(source, mask)
                }
            }.getOrNull() ?: return@launch
            if (generation == normalGeneration && gen == sourceGeneration && _state.value.source === source) {
                _state.update { it.copy(relightNormals = normals) }
                scheduleRelightOverlay()
            }
        }
    }

    // ---------------------------------------------------------------- orientation

    private fun buildOriented(base: Bitmap, ori: Int): Bitmap {
        if (ori == 0 || base.width <= 0 || base.height <= 0) return base
        val m = Matrix()
        if (ori and 4 != 0) m.postScale(-1f, 1f, base.width / 2f, base.height / 2f)
        val steps = ori and 3
        if (steps != 0) m.postRotate(steps * 90f)
        return Bitmap.createBitmap(base, 0, 0, base.width, base.height, m, true)
    }

    private fun mapPoint(x: Float, y: Float, ori: Int): Pair<Float, Float> {
        var nx = x
        var ny = y
        if (ori and 4 != 0) nx = 1f - nx
        repeat(ori and 3) {
            val t = nx
            nx = 1f - ny
            ny = t
        }
        return nx.coerceIn(0f, 1f) to ny.coerceIn(0f, 1f)
    }

    private fun transformAnalysis(analysis: PhotoAnalysis, ori: Int): PhotoAnalysis {
        val (x, y) = mapPoint(analysis.subjectX, analysis.subjectY, ori)
        return analysis.copy(subjectX = x, subjectY = y)
    }

    private fun inversePoint(x: Float, y: Float, ori: Int): Pair<Float, Float> {
        var nx = x
        var ny = y
        repeat(ori and 3) {
            val t = nx
            nx = ny
            ny = 1f - t
        }
        if (ori and 4 != 0) nx = 1f - nx
        return nx.coerceIn(0f, 1f) to ny.coerceIn(0f, 1f)
    }

    private fun rotateOrientationCW(ori: Int): Int = (((ori and 3) + 1) and 3) or (ori and 4)

    private fun flipOrientation(ori: Int): Int {
        val s = ori and 3
        val mirrored = ori and 4 != 0
        val newSteps = (4 - s) and 3
        return newSteps or if (mirrored) 0 else 4
    }

    fun rotate90() {
        val current = _state.value
        val base = baseSource ?: return
        if (current.source == null) return
        record("rotate-90", force = true)
        val newOri = rotateOrientationCW(orientation)
        orientation = newOri
        val c = current.crop
        val newCrop = CropRect(
            left = 1f - c.bottom,
            top = c.left,
            right = 1f - c.top,
            bottom = c.right,
            aspectLock = if (c.aspectLock > 0f) 1f / c.aspectLock else c.aspectLock,
            straighten = c.straighten
        )
        val newLight = current.light.copy(
            x = (1f - current.light.y).coerceIn(0f, 1f),
            y = current.light.x.coerceIn(0f, 1f)
        )
        _state.update { it.copy(crop = newCrop, light = newLight, isTransformed = newOri != 0) }
        regenerateOrientation(base)
    }

    fun flipHorizontal() {
        val current = _state.value
        val base = baseSource ?: return
        if (current.source == null) return
        record("flip-h", force = true)
        val newOri = flipOrientation(orientation)
        orientation = newOri
        val c = current.crop
        val newCrop = c.copy(left = 1f - c.right, right = 1f - c.left)
        val newLight = current.light.copy(x = (1f - current.light.x).coerceIn(0f, 1f))
        _state.update { it.copy(crop = newCrop, light = newLight, isTransformed = newOri != 0) }
        regenerateOrientation(base)
    }

    private fun regenerateOrientation(base: Bitmap) {
        val gen = ++sourceGeneration
        val ori = orientation
        viewModelScope.launch {
            val oriented = withContext(Dispatchers.Default) { buildOriented(base, ori) }
            val mask = baseMask?.let { withContext(Dispatchers.Default) { buildOriented(it, ori) } }
            if (gen != sourceGeneration) return@launch
            depthMap = null
            _state.update {
                it.copy(
                    source = oriented,
                    subjectMask = mask,
                    analysis = baseAnalysis?.let { a -> transformAnalysis(a, ori) },
                    isTransformed = ori != 0,
                    thumbs = emptyMap(),
                    lutThumbs = emptyMap(),
                    relightOverlay = null,
                    relightShadow = null,
                    bloomOverlay = null,
                    squareBg = null
                )
            }
            afterSourceChanged(oriented, mask)
        }
    }

    private suspend fun restoreOrientation(ori: Int) {
        val base = baseSource ?: return
        val gen = ++sourceGeneration
        val oriented = withContext(Dispatchers.Default) { buildOriented(base, ori) }
        val mask = baseMask?.let { withContext(Dispatchers.Default) { buildOriented(it, ori) } }
        if (gen != sourceGeneration) return
        depthMap = null
        _state.update {
            it.copy(
                source = oriented,
                subjectMask = mask,
                analysis = baseAnalysis?.let { a -> transformAnalysis(a, ori) },
                isTransformed = ori != 0,
                thumbs = emptyMap(),
                lutThumbs = emptyMap(),
                relightOverlay = null,
                relightShadow = null,
                bloomOverlay = null,
                squareBg = null
            )
        }
        afterSourceChanged(oriented, mask)
    }

    private fun afterSourceChanged(source: Bitmap, mask: Bitmap?) {
        rebuildThumbs(source)
        scheduleLutPreview()
        scheduleRelightOverlay()
        scheduleBlurOverlay()
        scheduleSquareBg()
        scheduleLutThumbs()
        prepareNormals(source, mask)
        estimateDepth(source)
        scheduleSessionSave()
    }

    // ---------------------------------------------------------------- history

    private fun record(key: String, force: Boolean = false, label: String = humanizeKey(key)) {
        if (_state.value.source == null) return
        val now = SystemClock.elapsedRealtime()
        if (!force && key == lastHistoryKey && now - lastHistoryAt < 700L) {
            lastHistoryAt = now
            _state.update { it.copy(unsavedChanges = true) }
            scheduleSessionSave()
            return
        }
        undoStack.addLast(snapshot(label))
        while (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        lastHistoryKey = key
        lastHistoryAt = now
        _state.update { it.copy(canUndo = true, canRedo = false, unsavedChanges = true) }
        scheduleSessionSave()
    }

    private fun humanizeKey(key: String): String {
        val cleaned = key.substringAfterLast('.').replace('-', ' ').replace('_', ' ')
        return cleaned.split(' ').filter { it.isNotBlank() }.joinToString(" ") { word ->
            word.replaceFirstChar { it.uppercaseChar() }
        }.ifBlank { "Edit" }
    }

    private fun snapshot(label: String = "") = EditSnapshot(
        label = label,
        orientation = orientation,
        adjustments = _state.value.adjustments,
        lookId = _state.value.look.id,
        lookStrength = _state.value.lookStrength,
        light = _state.value.light,
        lut = _state.value.lut,
        lutName = _state.value.lutName,
        lutStrength = _state.value.lutStrength,
        crop = _state.value.crop,
        squarePic = _state.value.squarePic,
        squareBlur = _state.value.squareBlur,
        squareBgStyle = _state.value.squareBgStyle,
        curve = _state.value.curve,
        hsl = _state.value.hsl,
        studio = _state.value.studio
    )

    private fun applySnapshot(snapshot: EditSnapshot) {
        val orientationChanged = snapshot.orientation != orientation
        orientation = snapshot.orientation
        _state.update {
            it.copy(
                adjustments = snapshot.adjustments,
                look = Looks.byId[snapshot.lookId] ?: Looks.Original,
                lookStrength = snapshot.lookStrength,
                light = snapshot.light,
                lut = snapshot.lut,
                lutName = snapshot.lutName,
                lutStrength = snapshot.lutStrength,
                crop = snapshot.crop,
                squarePic = snapshot.squarePic,
                isTransformed = snapshot.orientation != 0,
                squareBlur = snapshot.squareBlur,
                squareBgStyle = snapshot.squareBgStyle,
                curve = snapshot.curve,
                hsl = snapshot.hsl,
                studio = snapshot.studio,
                unsavedChanges = true
            )
        }
        scheduleSessionSave()
        if (orientationChanged) {
            viewModelScope.launch { restoreOrientation(snapshot.orientation) }
        } else {
            scheduleLutPreview()
            scheduleRelightOverlay()
            scheduleBlurOverlay()
            scheduleSquareBg()
        }
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(snapshot(previous.label))
        applySnapshot(previous)
        lastHistoryKey = null
        _state.update {
            it.copy(
                canUndo = undoStack.isNotEmpty(),
                canRedo = true,
                message = if (previous.label.isBlank()) "Undone" else "Undid ${previous.label}"
            )
        }
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(snapshot(next.label))
        applySnapshot(next)
        lastHistoryKey = null
        _state.update {
            it.copy(
                canUndo = true,
                canRedo = redoStack.isNotEmpty(),
                message = if (next.label.isBlank()) "Redone" else "Redid ${next.label}"
            )
        }
    }

    // ---------------------------------------------------------------- adjustments & looks

    fun updateAdjustments(key: String, transform: (Adjustments) -> Adjustments) {
        record(key)
        _state.update { it.copy(adjustments = transform(it.adjustments)) }
        scheduleBlurOverlay()
        if (key == "adj.skinSmooth") scheduleLutPreview()
    }

    fun resetAdjustments() {
        record("reset-adjustments", force = true, label = "Reset Adjust")
        _state.update { it.copy(adjustments = Adjustments.Neutral) }
        scheduleBlurOverlay()
        scheduleLutPreview()
    }

    fun autoWhiteBalance() {
        val src = baseSource ?: return
        val pixels = IntArray(64 * 64)
        val proxy = src.scale(64, 64, true)
        proxy.getPixels(pixels, 0, 64, 0, 0, 64, 64)
        if (proxy !== src) proxy.recycle()
        var sr = 0.0; var sg = 0.0; var sb = 0.0
        for (c in pixels) {
            sr += (c shr 16) and 0xFF
            sg += (c shr 8) and 0xFF
            sb += c and 0xFF
        }
        val avgR = (sr / pixels.size).toFloat()
        val avgG = (sg / pixels.size).toFloat()
        val avgB = (sb / pixels.size).toFloat()
        val warmth = (-((avgR - avgB) / (avgR + avgB + 1f)) * 1.6f).coerceIn(-0.6f, 0.6f)
        val tint = (((avgG - (avgR + avgB) * 0.5f) / 255f) * 1.6f).coerceIn(-0.6f, 0.6f)
        updateAdjustments("adj.autoWb") { it.copy(warmth = warmth, tint = tint) }
        _state.update { it.copy(message = "Auto white balance applied") }
    }

    fun setCurve(curve: ToneCurve) {
        record("curve")
        _state.update { it.copy(curve = curve) }
        scheduleLutPreview()
    }

    fun resetCurve() {
        record("curve-reset", force = true, label = "Reset Curve")
        _state.update { it.copy(curve = ToneCurve.Identity) }
        scheduleLutPreview()
    }

    fun setHsl(hsl: HslSettings, key: String) {
        record(key)
        _state.update { it.copy(hsl = hsl) }
        scheduleLutPreview()
    }

    fun resetHsl() {
        record("hsl-reset", force = true, label = "Reset HSL")
        _state.update { it.copy(hsl = HslSettings()) }
        scheduleLutPreview()
    }

    fun setLook(look: Look) {
        val current = _state.value
        if (current.look.id == look.id) return
        record("look", force = true)
        _state.update { state ->
            state.copy(
                look = look,
                lookStrength = if (look.id == Looks.Original.id) 1f else state.lookStrength
            )
        }
        scheduleBlurOverlay()
    }

    fun setLookStrength(strength: Float) {
        record("look-strength")
        _state.update { it.copy(lookStrength = strength.coerceIn(0f, 1f)) }
        scheduleBlurOverlay()
    }

    // ---------------------------------------------------------------- light

    fun updateLight(key: String, transform: (PortraitLight) -> PortraitLight) {
        record(key)
        _state.update { it.copy(light = transform(it.light)) }
        scheduleRelightOverlay()
    }

    fun setLightEnabled(enabled: Boolean) {
        record("light-enabled", force = true)
        _state.update { state ->
            val analysis = state.analysis
            val untouched = state.light.x == 0.5f && state.light.y == 0.38f
            val light = if (enabled && analysis != null && untouched) {
                state.light.copy(
                    enabled = true,
                    x = analysis.subjectX,
                    y = (analysis.subjectY - 0.06f).coerceIn(0.06f, 0.94f)
                )
            } else state.light.copy(enabled = enabled)
            state.copy(light = light)
        }
        scheduleLutPreview()
        scheduleRelightOverlay()
    }

    fun setLightSubjectOnly(subjectOnly: Boolean) {
        record("light-subject-only", force = true)
        _state.update {
            it.copy(
                light = it.light.copy(
                    subjectOnly = subjectOnly,
                    spill = if (subjectOnly) it.light.spill else 1f
                )
            )
        }
        scheduleRelightOverlay()
    }

    fun brightenFace(value: Float) {
        record("brighten-face")
        _state.update { state ->
            val analysis = state.analysis
            val untouched = state.light.x == 0.5f && state.light.y == 0.38f
            val light = if (analysis != null && untouched) {
                state.light.copy(
                    enabled = true,
                    intensity = value.coerceIn(0f, 100f),
                    x = analysis.subjectX,
                    y = (analysis.subjectY - 0.06f).coerceIn(0.06f, 0.94f),
                    azimuth = 30f,
                    elevation = 35f
                )
            } else state.light.copy(enabled = true, intensity = value.coerceIn(0f, 100f))
            state.copy(light = light)
        }
        scheduleRelightOverlay()
    }

    fun autoPlaceLight() {
        record("auto-place", force = true)
        _state.update { state ->
            val analysis = state.analysis ?: return@update state
            state.copy(
                light = state.light.copy(
                    enabled = true,
                    x = analysis.subjectX,
                    y = (analysis.subjectY - 0.06f).coerceIn(0.05f, 0.95f),
                    azimuth = 30f,
                    elevation = 35f,
                    intensity = if (state.light.intensity <= 1f) 42f else state.light.intensity
                )
            )
        }
        scheduleRelightOverlay()
    }

    fun resetLight() {
        record("light-reset", force = true, label = "Reset Light")
        _state.update { it.copy(light = PortraitLight()) }
        scheduleLutPreview()
        scheduleRelightOverlay()
    }

    // ---------------------------------------------------------------- crop & square

    fun updateCrop(crop: CropRect) {
        record("crop-drag")
        val l = crop.left.coerceIn(0f, 0.90f)
        val t = crop.top.coerceIn(0f, 0.90f)
        val r = clampFloat(crop.right, l + 0.08f, 1f)
        val b = clampFloat(crop.bottom, t + 0.08f, 1f)
        _state.update { it.copy(crop = crop.copy(left = l, top = t, right = r, bottom = b)) }
    }

    private fun clampFloat(value: Float, min: Float, max: Float): Float =
        if (max <= min) min else value.coerceIn(min, max)

    fun setCropAspect(aspectLock: Float) {
        record("crop-aspect", force = true)
        _state.update { state ->
            val src = state.source
            if (aspectLock == 0f || src == null || src.width <= 0 || src.height <= 0) {
                state.copy(crop = state.crop.copy(aspectLock = 0f))
            } else {
                val photoAspect = src.width.toFloat() / src.height.toFloat()
                val targetAspect = if (aspectLock < 0f) photoAspect else aspectLock
                val normRatio = (targetAspect / photoAspect).coerceAtLeast(0.05f)
                val cx = (state.crop.left + state.crop.right) * 0.5f
                val cy = (state.crop.top + state.crop.bottom) * 0.5f
                val curAreaScale = kotlin.math.sqrt((state.crop.width * state.crop.height).coerceIn(0.15f, 1f))
                val maxW = if (normRatio >= 1f) 1f else normRatio
                val maxH = if (normRatio >= 1f) 1f / normRatio else 1f
                val scale = if (aspectLock < 0f) 1f else curAreaScale.coerceIn(0.55f, 1f)
                val nw = clampFloat(maxW * scale, 0.08f, 1f)
                val nh = clampFloat(maxH * scale, 0.08f, 1f)
                val left = clampFloat(cx - nw * 0.5f, 0f, 1f - nw)
                val top = clampFloat(cy - nh * 0.5f, 0f, 1f - nh)
                state.copy(
                    crop = state.crop.copy(
                        left = left,
                        top = top,
                        right = left + nw,
                        bottom = top + nh,
                        aspectLock = aspectLock
                    )
                )
            }
        }
    }

    fun setCropStraighten(degrees: Float) {
        record("crop-straighten")
        _state.update { state ->
            state.copy(crop = state.crop.copy(straighten = degrees.coerceIn(-45f, 45f)))
        }
    }

    fun resetCrop() {
        record("crop-reset", force = true)
        _state.update { it.copy(crop = CropRect.Full) }
    }

    fun setSquarePic(enabled: Boolean) {
        record("square-pic", force = true)
        _state.update { it.copy(squarePic = enabled) }
        scheduleSquareBg()
    }

    fun setSquareBlur(blur: Float) {
        record("square-blur")
        _state.update { it.copy(squareBlur = blur.coerceIn(0.15f, 1f)) }
        scheduleSquareBg()
    }

    fun setSquareBgStyle(style: SquareBgStyle) {
        record("square-style", force = true)
        _state.update { it.copy(squareBgStyle = style) }
        scheduleSquareBg()
    }

    // ---------------------------------------------------------------- auto & reset

    fun setAutoRescueStrength(strength: Float) {
        settingsStore.autoRescueStrength = strength.coerceIn(0.3f, 2f)
        _state.update { it.copy(autoRescueStrength = settingsStore.autoRescueStrength) }
    }

    fun autoEnhance() {
        val analysis = _state.value.analysis ?: return
        record("auto-enhance", force = true)
        _state.update { state ->
            val k = state.autoRescueStrength.coerceIn(0.3f, 2f)
            val adjustments = Adjustments(
                exposure = (analysis.suggestedExposure * k).coerceIn(-2f, 2f),
                contrast = (analysis.suggestedContrast * k).coerceIn(-1f, 1f),
                saturation = (analysis.suggestedSaturation * k).coerceIn(-1f, 1f),
                warmth = if (analysis.skinFraction > 0.03f) 0.06f * k else 0f
            )
            val light = if (analysis.subjectConfidence >= 0.25f && analysis.subjectLuma < 0.45f) {
                PortraitLight(
                    enabled = true,
                    x = analysis.subjectX,
                    y = (analysis.subjectY - 0.06f).coerceIn(0.06f, 0.94f),
                    intensity = ((24f + (0.45f - analysis.subjectLuma) * 55f) * k).coerceIn(0f, 100f),
                    radius = 0.58f,
                    warmth = 0.30f,
                    style = state.light.style
                )
            } else state.light
            state.copy(
                adjustments = adjustments,
                look = Looks.Original,
                lookStrength = 1f,
                light = light,
                message = "Auto rescue applied"
            )
        }
        scheduleLutPreview()
        scheduleRelightOverlay()
        scheduleBlurOverlay()
    }

    fun setStudio(value: StudioRecipe) {
        if (_state.value.studio == value) return
        record("studio")
        _state.update { it.copy(studio = value) }
        scheduleLutPreview()
    }

    fun resetAll() {
        record("reset-all", force = true)
        _state.update { it.copy(studio = StudioRecipe()) }
        val hadOrientation = orientation != 0
        orientation = 0
        _state.update {
            it.copy(
                adjustments = Adjustments.Neutral,
                look = Looks.Original,
                lookStrength = 1f,
                light = PortraitLight(),
                crop = CropRect.Full,
                squarePic = false,
                isTransformed = false,
                curve = ToneCurve.Identity,
                hsl = HslSettings(),
                lut = null,
                lutName = null,
                lutStrength = 1f,
                lutPreview = null
            )
        }
        scheduleLutPreview()
        scheduleRelightOverlay()
        scheduleBlurOverlay()
        scheduleSquareBg()
        deletePersistedLut()
        if (hadOrientation) {
            viewModelScope.launch { restoreOrientation(0) }
        }
        _state.update { it.copy(message = "All edits reset") }
    }

    fun setCompare(compare: Boolean) {
        _state.update { it.copy(compare = compare, compareSplit = false) }
    }

    fun cycleCompare() {
        _state.update {
            when {
                it.compare -> it.copy(compare = false, compareSplit = true)
                it.compareSplit -> it.copy(compare = false, compareSplit = false)
                else -> it.copy(compare = true, compareSplit = false)
            }
        }
    }

    fun setSplitFraction(fraction: Float) {
        _state.update { it.copy(splitFraction = fraction.coerceIn(0.05f, 0.95f)) }
    }

    // ---------------------------------------------------------------- LUTs

    fun importLut(uri: Uri) = importLuts(listOf(uri))

    fun importLuts(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val dir = File(filesDir, "luts").apply { mkdirs() }
                    var lastLut: Lut3D? = null
                    var importedCount = 0
                    for (uri in uris) {
                        val text = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: continue
                        val displayName = (queryDisplayName(uri) ?: "Imported LUT").substringBeforeLast('.')
                        val lut = runCatching { CubeLutParser.parse(text, displayName) }.getOrNull() ?: continue
                        val safeName = displayName.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(48).ifBlank { "lut_$importedCount" }
                        File(dir, "$safeName.cube").writeText(text)
                        File(dir, "active.cube").writeText(text)
                        lastLut = lut
                        importedCount++
                    }
                    val lut = lastLut ?: error("No valid 3D .cube LUT found.")
                    Pair(lut, importedCount)
                }
            }
            refreshSavedLuts()
            result.onSuccess { (lut, count) ->
                record("lut-import", force = true)
                _state.update {
                    it.copy(
                        lut = lut,
                        lutName = lut.title,
                        lutStrength = 1f,
                        message = if (count > 1) "$count LUTs imported · active: ${lut.title}"
                        else "LUT loaded · ${lut.size}³ · ${lut.title}"
                    )
                }
                scheduleLutPreview()
            }.onFailure { error ->
                _state.update { it.copy(message = "LUT rejected: ${error.message}") }
            }
        }
    }

    fun selectSavedLut(entry: LutFileEntry) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val file = File(entry.path)
                    val text = file.readText()
                    val lut = CubeLutParser.parse(text, entry.name)
                    val dir = File(filesDir, "luts").apply { mkdirs() }
                    File(dir, "active.cube").writeText(text)
                    lut
                }
            }
            result.onSuccess { lut ->
                record("lut-select", force = true)
                _state.update {
                    it.copy(
                        lut = lut,
                        lutName = entry.name,
                        lutStrength = if (it.lut == null) 1f else it.lutStrength,
                        message = "LUT · ${entry.name}"
                    )
                }
                scheduleLutPreview()
            }.onFailure { error ->
                _state.update { it.copy(message = "Could not load LUT: ${error.message}") }
            }
        }
    }

    fun refreshSavedLuts() {
        viewModelScope.launch(Dispatchers.IO) {
            val entries = ArrayList<LutFileEntry>()
            val seen = HashSet<String>()
            val internalDir = File(filesDir, "luts")
            val downloadDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LUTs")
            for (dir in listOf(internalDir, downloadDir)) {
                val files = runCatching {
                    dir.listFiles { f -> f.isFile && f.extension.equals("cube", ignoreCase = true) && f.name != "active.cube" }
                }.getOrNull() ?: continue
                for (f in files.sortedBy { it.name.lowercase(Locale.US) }) {
                    val cleanName = f.nameWithoutExtension.replace('_', ' ').trim()
                    val key = cleanName.lowercase(Locale.US)
                    if (seen.add(key)) {
                        entries.add(LutFileEntry(id = f.absolutePath, name = cleanName, path = f.absolutePath))
                    }
                }
            }
            _state.update { it.copy(savedLuts = entries) }
            scheduleLutThumbs()
        }
    }

    fun toggleFavouriteLook(lookId: String) {
        val next = _state.value.favouriteLooks.toMutableSet()
        if (!next.add(lookId)) next.remove(lookId)
        settingsStore.favouriteLooks = next
        _state.update { it.copy(favouriteLooks = next) }
    }

    fun toggleFavouriteLut(lutId: String) {
        val next = _state.value.favouriteLuts.toMutableSet()
        if (!next.add(lutId)) next.remove(lutId)
        settingsStore.favouriteLuts = next
        _state.update { it.copy(favouriteLuts = next) }
    }

    fun isFavouriteLook(lookId: String): Boolean = lookId in _state.value.favouriteLooks

    fun scheduleLutThumbs() {
        val snapshot = _state.value
        val source = snapshot.source
        val entries = snapshot.savedLuts
        if (source == null || entries.isEmpty()) {
            if (snapshot.lutThumbs.isNotEmpty()) _state.update { it.copy(lutThumbs = emptyMap()) }
            return
        }
        if (snapshot.lutThumbs.isNotEmpty() && entries.all { it.id in snapshot.lutThumbs }) return
        val generation = ++lutThumbGeneration
        lutThumbJob?.cancel()
        lutThumbJob = viewModelScope.launch(Dispatchers.Default) {
            val base = PhotoRenderer.render(
                source = source,
                adjustments = Adjustments.Neutral,
                look = Looks.Original,
                lookStrength = 1f,
                light = PortraitLight(enabled = false),
                maxDim = LUT_THUMB_DIM,
                bakeEffects = false
            )
            val produced = LinkedHashMap<String, Bitmap>()
            for (entry in entries) {
                if (generation != lutThumbGeneration) break
                val thumb = runCatching {
                    val text = File(entry.path).readText()
                    val lut = CubeLutParser.parse(text, entry.name)
                    PhotoRenderer.render(
                        source = base,
                        adjustments = Adjustments.Neutral,
                        look = Looks.Original,
                        lookStrength = 1f,
                        light = PortraitLight(enabled = false),
                        maxDim = LUT_THUMB_DIM,
                        lut = lut,
                        lutStrength = 1f,
                        bakeEffects = false
                    )
                }.getOrNull() ?: continue
                produced[entry.id] = thumb
                if (generation == lutThumbGeneration && _state.value.source === source) {
                    _state.update { it.copy(lutThumbs = LinkedHashMap(produced)) }
                }
            }
            base.recycle()
        }
    }

    fun setLutStrength(strength: Float) {
        record("lut-strength")
        _state.update { it.copy(lutStrength = strength.coerceIn(0f, 1f)) }
        scheduleLutPreview()
    }

    fun clearLut() {
        record("lut-clear", force = true)
        _state.update {
            it.copy(
                lut = null,
                lutName = null,
                lutStrength = 1f,
                lutPreview = null,
                message = "LUT removed"
            )
        }
        deletePersistedLut()
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    // ---------------------------------------------------------------- preview jobs

    private fun scheduleLutPreview() {
        val snapshot = _state.value
        val source = snapshot.source
        val gpuLutPath = snapshot.studio.isNeutral && GpuLut.isSupported && snapshot.lut != null &&
            !snapshot.light.enabled &&
            snapshot.curve.isIdentity &&
            snapshot.hsl.isIdentity &&
            snapshot.adjustments.skinSmooth <= 0.01f
        val needBake = source != null && (
            !snapshot.studio.isNeutral ||
            !snapshot.curve.isIdentity ||
                !snapshot.hsl.isIdentity ||
                snapshot.adjustments.skinSmooth > 0.01f ||
                (snapshot.lut != null && !gpuLutPath)
            )
        if (!needBake) {
            previewGeneration++
            lutJob?.cancel()
            if (snapshot.lutPreview != null) {
                _state.update { it.copy(lutPreview = null) }
                scheduleRelightOverlay()
            }
            return
        }
        val generation = ++previewGeneration
        lutJob?.cancel()
        lutJob = viewModelScope.launch {
            delay(80)
            val preview = withContext(Dispatchers.Default) {
                PhotoRenderer.render(
                    source = source,
                    adjustments = Adjustments(skinSmooth = snapshot.adjustments.skinSmooth),
                    look = Looks.Original,
                    lookStrength = 1f,
                    light = PortraitLight(enabled = false),
                    maxDim = if (snapshot.lut != null) 1280 else 1024,
                    lut = snapshot.lut,
                    lutStrength = snapshot.lutStrength,
                    subjectMask = snapshot.subjectMask,
                    bakeEffects = false,
                    studio = snapshot.studio,
                    curve = snapshot.curve,
                    hsl = snapshot.hsl
                )
            }
            if (generation == previewGeneration && _state.value.source === source) {
                _state.update { it.copy(lutPreview = preview) }
                scheduleRelightOverlay()
            }
        }
    }

    private fun scheduleRelightOverlay() {
        val snapshot = _state.value
        val normals = snapshot.relightNormals
        val light = snapshot.light
        if (!light.enabled || normals == null || snapshot.source == null) {
            if (snapshot.relightOverlay != null || snapshot.relightShadow != null) {
                _state.update { it.copy(relightOverlay = null, relightShadow = null) }
            }
            return
        }
        val generation = ++overlayGeneration
        overlayJob?.cancel()
        overlayJob = viewModelScope.launch {
            delay(16)
            val source = snapshot.source
            val baseForRelight = snapshot.lutPreview ?: source
            val layers = withContext(Dispatchers.Default) { RelightMap.layers(normals, light, baseForRelight) }
            if (generation == overlayGeneration && _state.value.source === source) {
                _state.update { it.copy(relightOverlay = layers?.light, relightShadow = layers?.shadow) }
            }
        }
    }

    private fun scheduleBlurOverlay() {
        val snapshot = _state.value
        val source = snapshot.source
        val scaledLook = snapshot.look.scaled(snapshot.lookStrength)
        val bloom = snapshot.adjustments.bloom + scaledLook.bloom
        val halation = snapshot.adjustments.halation + scaledLook.halation
        val sharpness = snapshot.adjustments.sharpness + scaledLook.sharpness
        if (source == null || (bloom <= 0.01f && halation <= 0.01f && sharpness <= 0.01f)) {
            if (snapshot.bloomOverlay != null) _state.update { it.copy(bloomOverlay = null) }
            return
        }
        val generation = ++blurGeneration
        blurJob?.cancel()
        blurJob = viewModelScope.launch {
            delay(24)
            val overlay = withContext(Dispatchers.Default) { RelightMap.blurredCopy(source, 384) }
            if (generation == blurGeneration && _state.value.source === source) {
                _state.update { it.copy(bloomOverlay = overlay) }
            }
        }
    }

    private fun scheduleSquareBg() {
        val snapshot = _state.value
        val source = snapshot.source
        val need = snapshot.squarePic && snapshot.squareBgStyle == SquareBgStyle.Blur
        if (!need || source == null) {
            if (snapshot.squareBg != null) _state.update { it.copy(squareBg = null) }
            return
        }
        val generation = ++squareGeneration
        squareJob?.cancel()
        squareJob = viewModelScope.launch {
            delay(50)
            val bg = withContext(Dispatchers.Default) {
                RelightMap.squareBlurBackground(source, snapshot.squareBlur, 400)
            }
            if (generation == squareGeneration && _state.value.source === source) {
                _state.update { it.copy(squareBg = bg) }
            }
        }
    }

    // ---------------------------------------------------------------- export & share

    fun export() = startOutput(null)

    fun exportWithResult(onSaved: (Uri) -> Unit) = startOutput(null, onSaved)

    fun share(onReady: (Uri) -> Unit) = startOutput(onReady)

    private fun startOutput(onReady: ((Uri) -> Unit)?, onSaved: ((Uri) -> Unit)? = null) {
        val recipe = _state.value
        val source = recipe.source ?: return
        if (recipe.saving || recipe.sharing || recipe.batchProgress != null) return
        val uri = currentUriString?.toUri() ?: return
        val revision = snapshot()
        val document = baseSource
        val exif = sourceExif
        val options = outputOptions()
        val longest = max(source.width, source.height)
        val reload = originalSize()?.let { max(it.width, it.height) > longest } == true &&
            (options.limit == 0 || options.limit > longest)
        viewModelScope.launch {
            _state.update { it.copy(saving = onReady == null, sharing = onReady != null) }
            val outcome = runCatching {
                withContext(Dispatchers.Default) {
                    var input = source
                    try {
                        if (reload) {
                            val decoded = withContext(Dispatchers.IO) { decode(uri, options.limit) }.bitmap
                            input = buildOriented(decoded, revision.orientation)
                            if (input !== decoded) decoded.recycle()
                        }
                        renderOutput(input, recipe, options, exif, onReady != null)
                    } finally {
                        if (input !== source) input.recycle()
                    }
                }
            }
            if (document !== baseSource) return@launch
            val unchanged = revision == snapshot()
            _state.update {
                it.copy(
                    saving = false, sharing = false,
                    unsavedChanges = if (outcome.isSuccess && onReady == null && unchanged) false else it.unsavedChanges,
                    message = when {
                        outcome.exceptionOrNull() is OutOfMemoryError -> "Insufficient memory. Choose a smaller export size."
                        outcome.isFailure -> "Output failed: " + outcome.exceptionOrNull()?.message
                        onReady != null -> null
                        unchanged -> "Saved to Pictures/Anatej"
                        else -> "Saved earlier edit. New changes remain in your draft."
                    }
                )
            }
            outcome.getOrNull()?.let { (onReady ?: onSaved)?.invoke(it) }
        }
    }

    private data class OutputOptions(
        val limit: Int, val format: String, val quality: Int, val preserveExif: Boolean, val watermark: String
    )

    private fun outputOptions() = with(settingsStore) {
        OutputOptions(exportMaxDim, exportFormat, exportQuality, preserveExif,
            if (watermarkEnabled) watermarkText.trim() else "")
    }

    /** Caller owns input and any analysis images. All intermediates here are private. */
    private suspend fun renderOutput(
        input: Bitmap, recipe: EditorUiState, options: OutputOptions,
        exif: Map<String, String>, share: Boolean
    ): Uri {
        var output = PhotoRenderer.render(
            source = input, adjustments = recipe.adjustments, look = recipe.look,
            lookStrength = recipe.lookStrength, light = recipe.light, maxDim = options.limit,
            lut = recipe.lut, lutStrength = recipe.lutStrength,
            subjectMask = recipe.subjectMask, relightNormals = recipe.relightNormals,
            curve = recipe.curve, hsl = recipe.hsl, studio = recipe.studio
        )
        fun replace(next: Bitmap) {
            if (next !== output) output.recycle()
            output = next
        }
        try {
            replace(cropBitmap(output, recipe.crop))
            if (recipe.squarePic) replace(padToSquare(output, recipe.squareBgStyle, recipe.squareBlur))
            replace(StudioEffects.frame(output, recipe.studio))
            replace(applyWatermark(output, options.watermark))
            return withContext(Dispatchers.IO) {
                if (share) saveToShareCache(output, exif, options) else {
                    saveToGallery(output, exif, options)
                }
            }
        } finally {
            output.recycle()
        }
    }

    // ---------------------------------------------------------------- decode / encode

    private fun decode(uri: Uri, limit: Int = MAX_DECODE_DIM): LoadedPhoto {
        val exifMap = LinkedHashMap<String, String>()
        runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                for (tag in SAFE_EXIF_TAGS) {
                    val v = exif.getAttribute(tag)
                    if (!v.isNullOrBlank()) exifMap[tag] = v
                }
            }
        }
        val source = ImageDecoder.createSource(resolver, uri)
        var originalSize: Size? = null
        val name = queryDisplayName(uri) ?: "Untitled frame"
        val bitmap = try {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                originalSize = info.size
                val longest = max(info.size.width, info.size.height)
                if (limit > 0 && longest > limit) {
                    val scale = limit.toFloat() / longest
                    decoder.setTargetSize(
                        (info.size.width * scale).roundToInt().coerceAtLeast(1),
                        (info.size.height * scale).roundToInt().coerceAtLeast(1)
                    )
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (failure: ImageDecoder.DecodeException) {
            // Some RAW containers expose only an embedded JPEG through Android.
            val ext = name.substringAfterLast('.').lowercase()
            if (ext !in setOf("dng", "raf", "cr2", "nef", "arw", "orf", "rw2", "pef")) throw failure
            originalSize = null
            resolver.openInputStream(uri)?.use { ExifInterface(it).thumbnailBitmap }
                ?: error("No compatible RAW preview found. Import a developed JPEG or PNG.")
        }
        val label = if (originalSize == null) "Embedded preview · " + name.take(28) else name.take(48)
        return LoadedPhoto(bitmap, label, exifMap, originalSize ?: Size(bitmap.width, bitmap.height))
    }

    private fun queryDisplayName(uri: Uri): String? {
        val fromProvider = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        if (!fromProvider.isNullOrBlank()) return fromProvider
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    private fun cropBitmap(source: Bitmap, crop: CropRect): Bitmap {
        if (!crop.isCropped || source.width < 2 || source.height < 2) return source
        val left = clampFloat(crop.left, 0f, 0.95f).let { (it * source.width).roundToInt() }.coerceIn(0, source.width - 1)
        val top = clampFloat(crop.top, 0f, 0.95f).let { (it * source.height).roundToInt() }.coerceIn(0, source.height - 1)
        val right = clampFloat(crop.right, crop.left + 0.05f, 1f).let { (it * source.width).roundToInt() }
            .coerceIn(left + 1, source.width)
        val bottom = clampFloat(crop.bottom, crop.top + 0.05f, 1f).let { (it * source.height).roundToInt() }
            .coerceIn(top + 1, source.height)
        val outW = (right - left).coerceAtLeast(1)
        val outH = (bottom - top).coerceAtLeast(1)
        if (kotlin.math.abs(crop.straighten) <= 0.05f) {
            return Bitmap.createBitmap(source, left, top, outW, outH)
        }
        val out = createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val cx = left + outW * 0.5f
        val cy = top + outH * 0.5f
        val sZoom = straightenZoom(crop.straighten, outW.toFloat(), outH.toFloat())
        val m = Matrix().apply {
            postTranslate(-cx, -cy)
            postRotate(crop.straighten)
            postScale(sZoom, sZoom)
            postTranslate(outW * 0.5f, outH * 0.5f)
        }
        canvas.drawBitmap(
            source,
            m,
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
        )
        return out
    }

    private fun padToSquare(
        source: Bitmap,
        bgStyle: SquareBgStyle = SquareBgStyle.Blur,
        blurStrength: Float = 0.75f
    ): Bitmap {
        val side = maxOf(source.width, source.height)
        if (side == 0 || (source.width == side && source.height == side)) return source
        val out = createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        when (bgStyle) {
            SquareBgStyle.Black -> c.drawColor(android.graphics.Color.BLACK)
            SquareBgStyle.White -> c.drawColor(android.graphics.Color.WHITE)
            SquareBgStyle.Blur -> {
                val cover = createBitmap(side, side, Bitmap.Config.ARGB_8888)
                val coverScale = maxOf(side.toFloat() / source.width, side.toFloat() / source.height)
                val cw = source.width * coverScale
                val ch = source.height * coverScale
                val coverDst = android.graphics.RectF((side - cw) / 2f, (side - ch) / 2f, (side + cw) / 2f, (side + ch) / 2f)
                android.graphics.Canvas(cover).drawBitmap(
                    source, null, coverDst,
                    android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                )
                val sampleDim = (180 - (blurStrength.coerceIn(0.15f, 1f) * 116f)).roundToInt().coerceIn(56, 180)
                val b1 = RelightMap.blurredCopy(cover, sampleDim)
                val b2 = RelightMap.blurredCopy(b1, sampleDim)
                val blurred = RelightMap.blurredCopy(b2, sampleDim)
                b1.recycle(); b2.recycle()
                val stretched = blurred.scale(side, side, true)
                c.drawBitmap(stretched, 0f, 0f, null)
                if (stretched !== blurred) stretched.recycle()
                blurred.recycle()
                cover.recycle()
            }
        }
        val fitScale = minOf(side / source.width.toFloat(), side / source.height.toFloat())
        val dw = (source.width * fitScale).roundToInt().coerceIn(1, side)
        val dh = (source.height * fitScale).roundToInt().coerceIn(1, side)
        val rect = android.graphics.Rect((side - dw) / 2, (side - dh) / 2, (side + dw) / 2, (side + dh) / 2)
        c.drawBitmap(source, null, rect, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun applyWatermark(bitmap: Bitmap, text: String): Bitmap {
        if (text.isBlank()) return bitmap
        val copy = if (bitmap.isMutable) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = android.graphics.Canvas(copy)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(215, 255, 255, 255)
            textSize = (copy.width * 0.028f).coerceIn(18f, 96f)
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            setShadowLayer(4f, 0f, 2f, android.graphics.Color.argb(160, 0, 0, 0))
        }
        val margin = copy.width * 0.025f
        val available = (copy.width - 2 * margin).coerceAtLeast(1f)
        val measured = paint.measureText(text)
        if (measured > available) paint.textSize *= available / measured
        val w = paint.measureText(text)
        canvas.drawText(text, copy.width - margin - w, copy.height - margin, paint)
        return copy
    }

    private fun saveToGallery(bitmap: Bitmap, sourceExif: Map<String, String>, options: OutputOptions): Uri {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val formatPref = options.format
        val isPng = formatPref == "PNG"
        val isUltra = formatPref == "UltraHDR"
        val ext = if (isPng) "png" else "jpg"
        val mime = if (isPng) "image/png" else "image/jpeg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Anatej_${stamp}.${ext}")
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Anatej")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore rejected the file")
        try {
            val stream = resolver.openOutputStream(uri) ?: error("No output stream")
            stream.use { output ->
                val ok = when {
                    isPng -> bitmap.compress(Bitmap.CompressFormat.PNG, options.quality, output)
                    isUltra && UltraHdr.isSupported -> UltraHdr.encode(bitmap, options.quality, output)
                    else -> bitmap.compress(Bitmap.CompressFormat.JPEG, options.quality, output)
                }
                if (!ok) error("Image encoder failed")
            }
            if (options.preserveExif && sourceExif.isNotEmpty() && !(isUltra && UltraHdr.isSupported)) {
                runCatching {
                    resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                        val exif = ExifInterface(pfd.fileDescriptor)
                        for ((tag, value) in sourceExif) exif.setAttribute(tag, value)
                        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Anatej Photo Editor")
                        exif.saveAttributes()
                    }
                }
            }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            check(resolver.update(uri, done, null, null) > 0) { "Could not publish photo" }
            return uri
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }

    private fun saveToShareCache(bitmap: Bitmap, sourceExif: Map<String, String>, options: OutputOptions): Uri {
        val dir = File(cacheDir, "shared").apply { mkdirs() }
        val file = File.createTempFile("Anatej_", ".jpg", dir)
        val ultra = options.format == "UltraHDR" && UltraHdr.isSupported
        file.outputStream().use { output ->
            val ok = if (ultra) UltraHdr.encode(bitmap, options.quality, output)
            else bitmap.compress(Bitmap.CompressFormat.JPEG, options.quality, output)
            if (!ok) error("JPEG encoder failed")
        }
        if (options.preserveExif && sourceExif.isNotEmpty() && !ultra) {
            runCatching {
                val exif = ExifInterface(file)
                for ((tag, value) in sourceExif) exif.setAttribute(tag, value)
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Anatej Photo Editor")
                exif.saveAttributes()
            }
        }
        return FileProvider.getUriForFile(getApplication(), "$packageName.fileprovider", file)
    }

    fun savePreset(name: String, includeLight: Boolean = true, includeStudio: Boolean = true) {
        val clean = name.trim().take(32)
        if (clean.isBlank()) return
        val st = _state.value
        val preset = CustomPreset(
            id = "preset-" + System.currentTimeMillis().toString(36),
            name = clean,
            adjustments = st.adjustments,
            lookId = st.look.id,
            lookStrength = st.lookStrength,
            light = if (includeLight) st.light else PortraitLight(),
            studio = if (includeStudio) st.studio.copy(dabs = emptyList(), brush = 0f) else StudioRecipe(),
            curve = st.curve,
            hsl = st.hsl
        )
        val next = st.customPresets + preset
        projectStore.savePresets(next)
        _state.update { it.copy(customPresets = next, message = "Preset saved · ${clean}") }
    }

    fun applyPreset(id: String) {
        val preset = _state.value.customPresets.firstOrNull { it.id == id } ?: return
        record("preset-apply", force = true, label = "Apply Preset")
        _state.update {
            it.copy(
                adjustments = preset.adjustments,
                look = Looks.byId[preset.lookId] ?: Looks.Original,
                lookStrength = preset.lookStrength,
                light = preset.light,
                curve = preset.curve,
                hsl = preset.hsl,
                studio = preset.studio.copy(dabs = it.studio.dabs, brush = it.studio.brush),
                message = "Preset · ${preset.name}"
            )
        }
        scheduleLutPreview()
        scheduleRelightOverlay()
        scheduleBlurOverlay()
    }

    fun deletePreset(id: String) {
        val next = _state.value.customPresets.filterNot { it.id == id }
        projectStore.savePresets(next)
        _state.update { it.copy(customPresets = next) }
    }

    fun reloadFromSettings() {
        _state.update {
            it.copy(
                autoRescueStrength = settingsStore.autoRescueStrength,
                favouriteLooks = settingsStore.favouriteLooks,
                favouriteLuts = settingsStore.favouriteLuts
            )
        }
    }

    fun discardSession() {

        loadJob?.cancel(); maskJob?.cancel(); depthJob?.cancel(); lutJob?.cancel()
        overlayJob?.cancel(); blurJob?.cancel(); squareJob?.cancel()
        lutThumbJob?.cancel(); thumbJob?.cancel(); sessionJob?.cancel()
        currentUriString?.let(projectStore::clearSession)
        orientation = 0
        currentUriString = null
        baseSource = null; baseMask = null; baseAnalysis = null; depthMap = null
        sourceExif = emptyMap()
        undoStack.clear(); redoStack.clear()
        lastHistoryKey = null
        _state.update {
            EditorUiState(
                autoRescueStrength = settingsStore.autoRescueStrength,
                favouriteLooks = settingsStore.favouriteLooks,
                favouriteLuts = settingsStore.favouriteLuts,
                customPresets = it.customPresets
            )
        }
    }

    private var retryAction: (() -> Unit)? = null

    fun retryBatch() { retryAction?.invoke() }

    fun batchExport(uris: List<Uri>, groups: Set<String>) {
        val current = _state.value
        if (uris.isEmpty() || current.batchProgress != null || current.saving || current.sharing) return
        val recipe = current.forBatch(groups)
        val rotation = if ("Frame" in groups) orientation else 0
        runBatch(uris, recipe, rotation)
    }

    private fun runBatch(uris: List<Uri>, recipe: EditorUiState, rotation: Int) {
        if (_state.value.batchProgress != null || _state.value.saving || _state.value.sharing) return
        retryAction = null
        val options = outputOptions()
        viewModelScope.launch {
            val failed = mutableListOf<Uri>()
            var done = 0
            var skipped = 0
            for ((index, uri) in uris.withIndex()) {
                _state.update { it.copy(batchProgress = "Exporting " + (index + 1) + " / " + uris.size) }
                try {
                    val missingMask = withContext(Dispatchers.Default) {
                        val photo = withContext(Dispatchers.IO) { decode(uri, options.limit) }
                        val source = buildOriented(photo.bitmap, rotation)
                        if (source !== photo.bitmap) photo.bitmap.recycle()
                        var mask: Bitmap? = null
                        var normals: Bitmap? = null
                        try {
                            val needsMask = recipe.adjustments.skinSmooth > 0f ||
                                recipe.adjustments.backgroundDim > 0f || recipe.light.enabled
                            if (needsMask) mask = segmenter.segment(source)
                            if (recipe.light.enabled) {
                                val depth = depthEstimator.estimate(source)
                                normals = if (depth == null) RelightMap.build(source, mask)
                                    else RelightMap.buildFromDepth(source, depth, mask)
                            }
                            val local = recipe.copy(subjectMask = mask, relightNormals = normals)
                            renderOutput(source, local, options, photo.exif, false)
                            needsMask && mask == null
                        } finally {
                            normals?.recycle()
                            mask?.recycle()
                            source.recycle()
                        }
                    }
                    if (missingMask) skipped++
                    done++
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: OutOfMemoryError) {
                    failed.addAll(uris.drop(index))
                    android.util.Log.w("BatchExport", "Insufficient memory for original resolution", failure)
                    break
                } catch (failure: Exception) {
                    failed.add(uri)
                    android.util.Log.w("BatchExport", "Could not export item " + (index + 1), failure)
                }
            }
            if (failed.isNotEmpty()) retryAction = { runBatch(failed, recipe, rotation) }
            _state.update {
                it.copy(
                    failedBatchCount = failed.size,
                    batchProgress = null,
                    message = "Batch export complete · " + done + " / " + uris.size + " saved" +
                        if (skipped == 0) "" else " · No subject mask for " + skipped
                )
            }
        }
    }

    private fun loadPersistedLut() {
        viewModelScope.launch(Dispatchers.IO) {
            val file = File(File(filesDir, "luts"), "active.cube")
            if (!file.exists()) return@launch
            runCatching { CubeLutParser.parse(file.readText(), "Saved LUT") }
                .onSuccess { lut ->
                    _state.update { it.copy(lut = lut, lutName = lut.title) }
                    if (_state.value.source != null) scheduleLutPreview()
                }
        }
    }

    private fun deletePersistedLut() {
        runCatching { File(File(filesDir, "luts"), "active.cube").delete() }
    }

    override fun onCleared() {
        segmenter.close()
        depthEstimator.close()
        flushDraft()
        loadJob?.cancel()
        maskJob?.cancel()
        depthJob?.cancel()
        lutJob?.cancel()
        overlayJob?.cancel()
        blurJob?.cancel()
        squareJob?.cancel()
        lutThumbJob?.cancel()
        thumbJob?.cancel()
        sessionJob?.cancel()
    }

    private data class EditSnapshot(
        val label: String = "",
        val orientation: Int,
        val adjustments: Adjustments,
        val lookId: String,
        val lookStrength: Float,
        val light: PortraitLight,
        val lut: Lut3D?,
        val lutName: String?,
        val lutStrength: Float,
        val crop: CropRect,
        val squarePic: Boolean,
        val squareBlur: Float,
        val squareBgStyle: SquareBgStyle,
        val curve: ToneCurve,
        val hsl: HslSettings,
        val studio: StudioRecipe = StudioRecipe()
    )

    private data class LoadedPhoto(
        val bitmap: Bitmap,
        val name: String,
        val exif: Map<String, String>,
        val originalSize: Size
    )

    private companion object {
        const val MAX_DECODE_DIM = 2560
        const val THUMB_DIM = 144
        const val LUT_THUMB_DIM = 110
        val SAFE_EXIF_TAGS = listOf(
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
            ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.TAG_FLASH,
            "LensMake",
            "LensModel"
        )
    }
}
