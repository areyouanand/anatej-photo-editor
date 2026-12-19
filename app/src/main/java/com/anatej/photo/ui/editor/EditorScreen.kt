package com.anatej.photo.ui.editor

import androidx.core.content.edit
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anatej.photo.model.Adjustments
import com.anatej.photo.model.EditorUiState
import com.anatej.photo.model.HslSettings
import com.anatej.photo.model.ToneCurve
import com.anatej.photo.model.LightStyle
import com.anatej.photo.model.Look
import com.anatej.photo.model.LookSeries
import com.anatej.photo.model.Looks
import com.anatej.photo.model.LutFileEntry
import com.anatej.photo.model.PortraitLight
import com.anatej.photo.model.SquareBgStyle
import com.anatej.photo.ui.components.AnatejBackdrop
import com.anatej.photo.ui.components.AnatejButton
import com.anatej.photo.ui.components.AnatejSwitch
import com.anatej.photo.ui.components.MonoLabel
import com.anatej.photo.ui.components.PillChip
import com.anatej.photo.ui.components.ValueSlider
import com.anatej.photo.ui.theme.Pal
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class EditorTab(val label: String) {
    Looks("Looks"), Adjust("Adjust"), Light("Relight"), Frame("Frame")
}

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    state: EditorUiState,
    onBack: () -> Unit,
    onOpenPhoto: () -> Unit
) {
    var tabIndex by rememberSaveable { mutableIntStateOf(1) }
    var fullscreen by rememberSaveable(state.photoName) { mutableStateOf(false) }
    var fit by rememberSaveable(state.photoName) { mutableStateOf(state.squarePic) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val panels = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    if (exportOpen) StudioExport(state, viewModel, onDismiss = { exportOpen = false })
    var zoom by remember(state.source) { mutableFloatStateOf(1f) }
    var pan by remember(state.source) { mutableStateOf(Offset.Zero) }
    val tabs = EditorTab.entries
    val selectedTab = tabs[tabIndex.coerceIn(0, tabs.lastIndex)]
    val snackbar = remember { SnackbarHostState() }
    var showMask by rememberSaveable { mutableStateOf(false) }
    var gestureIsLight by rememberSaveable { mutableStateOf(true) }
    val context = LocalContext.current
    val lutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.importLuts(uris)
    }
    val requestBack: () -> Unit = {
        when {
            fullscreen -> fullscreen = false
            state.compare || state.compareSplit -> viewModel.setCompare(false)
            else -> { viewModel.flushDraft(); onBack() }
        }
    }
    BackHandler { requestBack() }
    val latest by rememberUpdatedState(state)
    val showingExport by rememberUpdatedState(exportOpen)
    LaunchedEffect(viewModel) {
        // Clearing a consumed event must not cancel it. A subsequent action should replace it.
        androidx.compose.runtime.snapshotFlow { latest.error to latest.message }
            .filter { (error, message) -> error != null || message != null }
            .collectLatest { (error, message) ->
                val notice = error ?: message ?: return@collectLatest
                if (error != null) viewModel.clearError() else viewModel.clearMessage()
                if (showingExport && notice == "Saved to Pictures/Anatej") return@collectLatest
                snackbar.showSnackbar(notice)
            }
    }
    LaunchedEffect(fullscreen) {
        if (fullscreen) snackbar.currentSnackbarData?.dismiss()
    }
    LaunchedEffect(selectedTab) { showMask = false }

    Box(Modifier.fillMaxSize()) {
        AnatejBackdrop {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                if (!fullscreen) EditorTopBar(
                    viewModel = viewModel,
                    state = state,
                    onBack = requestBack,
                    onDiscard = onBack,
                    onUndo = viewModel::undo,
                    onRedo = viewModel::redo,
                    onShare = {
                        viewModel.share { uri ->
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/jpeg"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(send, "Share photo"))
                            }
                        }
                    },
                    onExport = { exportOpen = true }
                )
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val wide = maxWidth >= 760.dp || (maxWidth > maxHeight * 1.45f && maxWidth >= 560.dp)
                    val rail: @Composable () -> Unit = {
                        ToolRail(tabIndex, tabs, expanded, wide) {
                            viewModel.setCompare(false)
                            expanded = it == tabIndex && !expanded
                            tabIndex = it
                        }
                    }
                    val previewBlock: @Composable (Modifier) -> Unit = { areaModifier ->
                        PreviewArea(
                            state = state,
                            viewModel = viewModel,
                            lightEditable = !fullscreen && selectedTab == EditorTab.Light && gestureIsLight,
                            cropEditable = !fullscreen && selectedTab == EditorTab.Frame && !fit,
                            showMask = !fullscreen && selectedTab == EditorTab.Light && showMask,
                            fullscreen = fullscreen,
                            zoom = zoom, pan = pan,
                            onTransform = { scale, offset -> zoom = scale; pan = offset },
                            toggleFullscreen = { fullscreen = !fullscreen },
                            onOpenPhoto = onOpenPhoto,
                            modifier = areaModifier
                                .fillMaxWidth()
                                .padding(if (fullscreen) 0.dp else 4.dp)
                        )
                    }
                    val panelBlock: @Composable (Modifier, RoundedCornerShape) -> Unit = { mod, shape ->
                        PanelContainer(modifier = mod, shape = shape) {
                            AnimatedContent(
                                targetState = selectedTab,
                                transitionSpec = {
                                    // Fade through the panel surface so two sets of labels never overlap.
                                    (fadeIn(tween(110, delayMillis = 70)) togetherWith fadeOut(tween(70))).using(null)
                                },
                                label = "Tool change"
                            ) { tab ->
                                panels.SaveableStateProvider(tab.name) {
                                    when (tab) {
                                        EditorTab.Light -> LightPanel(
                                            state = state,
                                            viewModel = viewModel,
                                            showMask = showMask,
                                            onShowMaskChange = { showMask = it },
                                            gestureIsLight = gestureIsLight,
                                            onInteractionMode = { gestureIsLight = it }
                                        )
                                        EditorTab.Adjust -> AdjustPanel(state, viewModel)
                                        EditorTab.Frame -> Column {
                                            Row(Modifier.padding(start = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                PillChip("Crop", !fit, onClick = { fit = false })
                                                PillChip("Square fit", fit, onClick = { fit = true })
                                            }
                                            if (fit) SquarePanel(state, viewModel) else CropPanel(state, viewModel)
                                        }
                                        EditorTab.Looks -> LooksPanel(
                                            state = state,
                                            viewModel = viewModel,
                                            onImportLut = { lutPicker.launch(arrayOf("*/*")) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (fullscreen) {
                        previewBlock(Modifier.fillMaxSize())
                    } else if (wide) {
                        val panelWidth = (maxWidth * if (expanded) 0.54f else 0.43f).coerceIn(300.dp, if (expanded) 620.dp else 460.dp)
                        Row(Modifier.fillMaxSize()) {
                            previewBlock(Modifier.weight(1f).fillMaxSize())
                            val animatedWidth by animateDpAsState(panelWidth, tween(200), label = "Tool width")
                            Column(Modifier.width(animatedWidth).fillMaxSize()) {
                                rail()
                                panelBlock(Modifier.weight(1f).fillMaxWidth(), RoundedCornerShape(12.dp))
                            }
                        }
                    } else {
                        val panelHeight = if (expanded) maxHeight * 0.64f else (maxHeight * if (selectedTab == EditorTab.Looks) 0.48f else 0.39f)
                            .coerceAtMost(if (selectedTab == EditorTab.Adjust) 260.dp else 350.dp)
                        Column(Modifier.fillMaxSize()) {
                            previewBlock(Modifier.weight(1f))
                            val animatedHeight by animateDpAsState(panelHeight, tween(200), label = "Tool height")
                            panelBlock(Modifier.fillMaxWidth().height(animatedHeight), RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                            rail()
                        }
                    }
                }
            }
        }
        if (!fullscreen) SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 56.dp, start = 12.dp, end = 12.dp),
            snackbar = { data ->
                androidx.compose.material3.Snackbar(
                    snackbarData = data, containerColor = Pal.Surface3, contentColor = Pal.Text
                )
            }
        )
    }
}

@Composable
private fun EditorTopBar(
    viewModel: EditorViewModel,
    state: EditorUiState,
    onBack: () -> Unit,
    onDiscard: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Pal.Text)
        }
        Spacer(Modifier.weight(1f))
        StudioActions(state, viewModel, onDiscard)
        GlyphButton("↶", "Undo", state.canUndo && !state.loading, onUndo)
        GlyphButton("↷", "Redo", state.canRedo && !state.loading, onRedo)
        GlyphButton("↗", "Share", !state.sharing && !state.saving && state.source != null, onShare)
        Spacer(Modifier.width(4.dp))
        AnatejButton(
            text = if (state.saving) "…" else "Export",
            onClick = onExport,
            enabled = !state.saving && !state.sharing && state.source != null,
            compact = true
        )
    }
}

@Composable
private fun GlyphButton(glyph: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(44.dp).semantics { contentDescription = description }
    ) {
        Text(
            text = glyph,
            style = MaterialTheme.typography.titleLarge,
            color = if (enabled) Pal.Text else Pal.TextDim.copy(alpha = 0.28f)
        )
    }
}

@Composable
private fun PreviewArea(
    state: EditorUiState,
    viewModel: EditorViewModel,
    lightEditable: Boolean,
    cropEditable: Boolean,
    showMask: Boolean,
    fullscreen: Boolean,
    zoom: Float,
    pan: Offset,
    onTransform: (Float, Offset) -> Unit,
    toggleFullscreen: () -> Unit,
    onOpenPhoto: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(2.dp)


    var holdCompare by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val source = state.source
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val frameModifier = if (source != null && source.width > 0 && source.height > 0 && maxWidth > 0.dp && maxHeight > 0.dp) {
            val targetAspect = when {
                state.squarePic && !cropEditable -> 1f
                !cropEditable && state.crop.isCropped ->
                    ((state.crop.width * source.width) / (state.crop.height * source.height)).coerceIn(0.25f, 4f)
                else -> (source.width.toFloat() / source.height.toFloat()).coerceIn(0.25f, 4f)
            }
            val containerAspect = maxWidth / maxHeight
            val (frameW, frameH) = if (targetAspect >= containerAspect) {
                maxWidth to (maxWidth / targetAspect).coerceIn(0.dp, maxHeight)
            } else {
                (maxHeight * targetAspect).coerceIn(0.dp, maxWidth) to maxHeight
            }
            Modifier
                .size(frameW, frameH)
                .border(1.dp, Pal.Line, shape)
                .clip(shape)
                .background(Color.Black)
        } else {
            Modifier
                .fillMaxSize()
                .border(1.dp, Pal.Line, shape)
                .clip(shape)
                .background(Color.Black)
        }

        Box(modifier = frameModifier) {
            if (source != null) {
                EditorCanvas(
                    onPhotoTap = toggleFullscreen,
                    bitmap = source,
                    adjustments = state.adjustments,
                    look = state.look,
                    lookStrength = state.lookStrength,
                    light = state.light,
                    lutPreview = state.lutPreview,
                    studio = state.studio,
                    lut = state.lut.takeIf { state.studio.isNeutral },
                    lutStrength = state.lutStrength,
                    subjectMask = state.subjectMask,
                    relightOverlay = state.relightOverlay,
                    relightShadow = state.relightShadow,
                    bloomOverlay = state.bloomOverlay,
                    compare = state.compare || holdCompare,
                    compareSplit = state.compareSplit && !holdCompare,
                    splitFraction = state.splitFraction,
                    onSplitChange = viewModel::setSplitFraction,
                    lightEditable = lightEditable,
                    cropEditable = cropEditable,
                    crop = state.crop,
                    onCropChange = viewModel::updateCrop,
                    squarePic = state.squarePic,
                    squareBgStyle = state.squareBgStyle,
                    squareBg = state.squareBg,
                    showMask = showMask,
                    zoom = zoom,
                    pan = pan,
                    onTransform = onTransform,
                    onCompareHold = { active ->
                        holdCompare = active
                        if (active) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onLightPosition = { x, y ->
                        viewModel.updateLight("light-position") { it.copy(x = x, y = y) }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (cropEditable) Modifier.padding(12.dp) else Modifier)
                )

                if (!fullscreen && !cropEditable) {
                    Row(Modifier.align(Alignment.BottomStart).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PreviewChip(if (state.compare) "Edited" else "Original", state.compare || holdCompare,
                            onClick = { viewModel.setCompare(!state.compare) })
                        PreviewChip(if (state.compareSplit) "Close split" else "Split", state.compareSplit,
                            onClick = {
                                if (state.compareSplit) viewModel.setCompare(false)
                                else { viewModel.setCompare(true); viewModel.cycleCompare() }
                            })
                    }
                    if (zoom > 1f) PreviewChip("Fit", false, Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                        onTransform(1f, Offset.Zero)
                    }
                }
            } else if (state.loading) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = Pal.Accent, strokeWidth = 2.dp, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(14.dp))
                    MonoLabel("READING PHOTO", color = Pal.TextDim)
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    MonoLabel("NO PHOTO YET", color = Pal.Accent)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Open a photo\nto start editing.",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Pal.Text,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(18.dp))
                    AnatejButton(text = "Choose photo", onClick = onOpenPhoto)
                }
            }
        }
    }
}

@Composable
private fun PreviewChip(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(100)
    val base = modifier
        .clip(shape)
        .background(Color.Black.copy(alpha = 0.55f))
        .border(1.dp, if (active) Pal.Accent.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.18f), shape)
    Box(
        modifier = (if (onClick != null) base.clickable { onClick() } else base)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (active) Pal.Accent else Color.White)
    }
}

@Composable
private fun ToolRail(selectedIndex: Int, tabs: List<EditorTab>, expanded: Boolean, wide: Boolean, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        tabs.forEachIndexed { index, tab ->
            val selected = index == selectedIndex
            val shape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(animateColorAsState(if (selected) Pal.Accent.copy(alpha = 0.16f) else Color.Transparent, tween(160), label = "Active tool").value)
                    .selectable(selected = selected, role = Role.Tab) { onSelect(index) }
                    .padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {

                Text(
                    text = tab.label + when {
                        !selected -> ""
                        wide -> if (expanded) " ›" else " ‹"
                        expanded -> " ⌄"
                        else -> " ⌃"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) Pal.Accent else Pal.TextDim,
                    fontSize = 13.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun PanelContainer(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape,
    content: @Composable () -> Unit
) {
    val sized = modifier
    Box(
        modifier = sized
            .border(1.dp, Pal.Line, shape)
            .clip(shape)
            .background(Pal.Surface)
    ) {
        content()
    }
}

@Composable
private fun PanelHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Pal.Text)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Pal.TextDim)
            }
        }
        if (trailing != null) trailing()
    }
}

@Composable
private fun MicroLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = Pal.TextDim,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    )
}

// -------------------------------------------------------------------- Auto

@Composable
private fun AutoPanel(state: EditorUiState, viewModel: EditorViewModel) {
    val analysis = state.analysis
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        PanelHeader(
            title = "Auto",
            subtitle = analysis?.suggestion ?: "Scan this photo to measure exposure and find the subject.",
            trailing = {
                Text(
                    text = "RESET ALL",
                    style = MaterialTheme.typography.labelSmall,
                    color = Pal.Danger.copy(alpha = 0.9f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(100))
                        .clickable(enabled = state.source != null) { viewModel.resetAll() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCell("MEDIAN", analysis?.let { "${(it.medianLuma * 100).roundToInt()}%" } ?: "—", Modifier.weight(1f))
            StatCell("SHADOWS", analysis?.let { "${(it.darkFraction * 100).roundToInt()}%" } ?: "—", Modifier.weight(1f))
            StatCell("RANGE", analysis?.let { "${(it.dynamicRange * 100).roundToInt()}%" } ?: "—", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = analysis?.verdict ?: "Not scanned yet",
            style = MaterialTheme.typography.titleMedium,
            color = Pal.Text
        )
        Spacer(Modifier.height(4.dp))
        ValueSlider(
            label = "Auto rescue strength",
            value = state.autoRescueStrength,
            range = 0.3f..2f,
            onChange = viewModel::setAutoRescueStrength,
            format = { "${(it * 100).roundToInt()}%" },
            enabled = state.source != null,
            defaultValue = 1f
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnatejButton(
                text = if (analysis == null) "Scan photo" else "Auto rescue",
                onClick = if (analysis == null) viewModel::rescan else viewModel::autoEnhance,
                modifier = Modifier.weight(1f),
                enabled = state.source != null
            )
            AnatejButton(
                text = "Scan again",
                onClick = viewModel::rescan,
                modifier = Modifier.weight(1f),
                enabled = state.source != null,
                filled = false
            )
        }
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Pal.Surface2)
            .border(1.dp, Pal.Line, shape)
            .padding(horizontal = 11.dp, vertical = 8.dp)
    ) {
        MonoLabel(label, color = Pal.TextDim, size = 8.5.sp)
        Spacer(Modifier.height(3.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, color = Pal.Text)
    }
}

// -------------------------------------------------------------------- Light

private data class LightPreset(
    val name: String,
    val azimuth: Float,
    val elevation: Float,
    val softness: Float,
    val fill: Float,
    val radius: Float,
    val intensity: Float,
    val warmth: Float
)

private val LightPresets = listOf(
    LightPreset("Natural", 30f, 35f, 0.5f, 0.22f, 0.6f, 42f, 0.30f),
    LightPreset("Rembrandt", 45f, 40f, 0.35f, 0.15f, 0.55f, 55f, 0.40f),
    LightPreset("Butterfly", 0f, 55f, 0.6f, 0.35f, 0.45f, 48f, 0.35f),
    LightPreset("Loop", 25f, 50f, 0.55f, 0.30f, 0.5f, 45f, 0.28f),
    LightPreset("Side", 75f, 25f, 0.3f, 0.10f, 0.5f, 60f, 0.45f),
    LightPreset("Top", 0f, 75f, 0.4f, 0.20f, 0.5f, 52f, 0.20f)
)

@Composable
private fun LightPanel(
    state: EditorUiState,
    viewModel: EditorViewModel,
    showMask: Boolean,
    onShowMaskChange: (Boolean) -> Unit,
    gestureIsLight: Boolean,
    onInteractionMode: (Boolean) -> Unit
) {
    val light = state.light
    val analysis = state.analysis
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        PanelHeader(
            title = "Portrait light",
            subtitle = if (!light.enabled) "Enable to position the light" else if (gestureIsLight) "Drag to move light" else "Pinch to zoom, drag to pan",
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SmallTextAction("RESET") { viewModel.resetLight() }
                    AnatejSwitch(checked = light.enabled, onCheckedChange = viewModel::setLightEnabled)
                }
            }
        )
        if (light.enabled) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillChip("Move light", gestureIsLight, onClick = { onInteractionMode(true) })
            PillChip("Pan photo", !gestureIsLight, onClick = { onInteractionMode(false) })
        }
        ValueSlider(
            label = "Brighten face",
            value = light.intensity.coerceIn(0f, 100f),
            range = 0f..100f,
            onChange = viewModel::brightenFace,
            format = { "${it.roundToInt()} / 100" },
            defaultValue = 42f
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnatejButton(
                text = "Auto-brighten",
                onClick = viewModel::autoPlaceLight,
                modifier = Modifier.weight(1f),
                enabled = analysis != null,
                compact = true
            )
            AnatejButton(
                text = if (showAdvanced) "Hide tools" else "Advanced tools",
                onClick = { showAdvanced = !showAdvanced },
                modifier = Modifier.weight(1f),
                filled = false,
                compact = true
            )
        }
        if (!showAdvanced) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Slide to brighten the face. Open Advanced tools for direction, colour and subject masking.",
                style = MaterialTheme.typography.bodySmall,
                color = Pal.TextDim
            )
            return@Column
        }
        Spacer(Modifier.height(4.dp))
        MicroLabel("KEY PRESETS")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LightPresets) { preset ->
                val selected = abs(light.azimuth - preset.azimuth) < 1f && abs(light.elevation - preset.elevation) < 1f
                PillChip(preset.name, selected, onClick = {
                    viewModel.updateLight("light-preset") {
                        it.copy(
                            enabled = true,
                            azimuth = preset.azimuth,
                            elevation = preset.elevation,
                            softness = preset.softness,
                            fill = preset.fill,
                            radius = preset.radius,
                            intensity = preset.intensity,
                            warmth = preset.warmth
                        )
                    }
                })
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MicroLabel("LIGHT DIRECTION")
            Spacer(Modifier.weight(1f))
            MonoLabel("AZ ${light.azimuth.roundToInt()}° · EL ${light.elevation.roundToInt()}°", color = Pal.TextDim)
        }
        DirectionPad(
            light = light,
            enabled = light.enabled,
            onDirection = { az, el ->
                viewModel.updateLight("light-direction") { it.copy(azimuth = az, elevation = el) }
            },
            modifier = Modifier.fillMaxWidth().height(104.dp)
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MicroLabel("STYLE")
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PillChip("Softbox", light.style == LightStyle.Softbox, onClick = {
                    viewModel.updateLight("light-style") { it.copy(style = LightStyle.Softbox) }
                })
                PillChip("Flashlight", light.style == LightStyle.Flashlight, onClick = {
                    viewModel.updateLight("light-style") { it.copy(style = LightStyle.Flashlight) }
                })
            }
        }

        ValueSlider(
            label = "Radius",
            value = light.radius,
            range = 0.1f..1.6f,
            onChange = { value -> viewModel.updateLight("light-radius") { it.copy(radius = value) } },
            format = { "${(((it - 0.1f) / 1.5f) * 100).roundToInt()}%" },
            enabled = light.enabled
        )
        ValueSlider(
            label = "Softness",
            value = light.softness,
            range = 0f..1f,
            onChange = { value -> viewModel.updateLight("light-softness") { it.copy(softness = value) } },
            format = { "${(it * 100).roundToInt()}%" },
            enabled = light.enabled,
            defaultValue = 0.5f
        )
        ValueSlider(
            label = "Fill / shadow lift",
            value = light.fill,
            range = 0f..1f,
            onChange = { value -> viewModel.updateLight("light-fill") { it.copy(fill = value) } },
            format = { "${(it * 100).roundToInt()}%" },
            enabled = light.enabled,
            defaultValue = 0.22f
        )
        ValueSlider(
            label = "Warmth",
            value = light.warmth,
            range = -1f..1f,
            onChange = { value -> viewModel.updateLight("light-warmth") { it.copy(warmth = value) } },
            format = ::signedPercent,
            enabled = light.enabled,
            defaultValue = 0.30f
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Column(Modifier.weight(1f)) {
                MonoLabel(
                    text = when {
                        state.maskScanning -> "SUBJECT MASK · SCANNING"
                        state.subjectMask != null -> "SUBJECT MASK · READY"
                        state.relightNormals != null -> "SURFACE RELIGHT · READY"
                        else -> "SUBJECT MASK · UNAVAILABLE"
                    },
                    color = if (state.subjectMask != null || state.relightNormals != null) Pal.Good else Pal.TextDim
                )
                Spacer(Modifier.height(4.dp))
                Text("Subject masking", style = MaterialTheme.typography.bodyMedium, color = Pal.Text)
            }
            if (state.subjectMask != null) {
                Text(
                    text = if (showMask) "HIDE MASK" else "VIEW MASK",
                    style = MaterialTheme.typography.labelSmall,
                    color = Pal.Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100))
                        .clickable { onShowMaskChange(!showMask) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            AnatejSwitch(checked = light.subjectOnly, onCheckedChange = viewModel::setLightSubjectOnly)
        }
        if (light.subjectOnly) {
            ValueSlider(
                label = "Background spill",
                value = light.spill,
                range = 0f..1f,
                onChange = { value -> viewModel.updateLight("light-spill") { it.copy(spill = value) } },
                format = { "${(it * 100).roundToInt()}%" },
                enabled = light.enabled,
                defaultValue = 0.05f
            )
        }
        MonoLabel(
            "LIGHT POSITION ${(light.x * 100).roundToInt()} / ${(light.y * 100).roundToInt()}" +
                if (analysis != null) " · SUBJECT CONFIDENCE ${(analysis.subjectConfidence * 100).roundToInt()}%" else "",
            color = Pal.TextDim
        )
    }
}

@Composable
private fun DirectionPad(
    light: PortraitLight,
    enabled: Boolean,
    onDirection: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(14.dp)
    val azimuth = light.azimuth
    val elevation = light.elevation
    Canvas(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(Pal.Surface2)
            .border(1.dp, Pal.Line, shape)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { offset ->
                        val nx = ((offset.x / size.width) * 2f - 1f).coerceIn(-1f, 1f)
                        val ny = (1f - offset.y / size.height).coerceIn(0f, 1f)
                        onDirection((nx * 90f).coerceIn(-90f, 90f), (ny * 90f).coerceIn(0f, 90f))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val nx = ((change.position.x / size.width) * 2f - 1f).coerceIn(-1f, 1f)
                        val ny = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                        onDirection((nx * 90f).coerceIn(-90f, 90f), (ny * 90f).coerceIn(0f, 90f))
                    }
                )
            }
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        drawLine(Pal.Line, Offset(0f, cy), Offset(size.width, cy), 1.dp.toPx())
        drawLine(Pal.Line, Offset(cx, 0f), Offset(cx, size.height), 1.dp.toPx())
        drawCircle(Pal.Line, radius = size.minDimension * 0.28f, style = Stroke(1.dp.toPx()))
        val px = cx + (azimuth / 90f) * (size.width / 2f - 14.dp.toPx())
        val py = cy - (elevation / 90f) * (size.height / 2f - 10.dp.toPx())
        drawLine(Color.White.copy(alpha = 0.4f), Offset(cx, cy), Offset(px, py), 1.5.dp.toPx())
        drawCircle(Pal.Accent, radius = 9.dp.toPx(), center = Offset(px, py))
        drawCircle(Color.White.copy(alpha = 0.85f), radius = 9.dp.toPx(), center = Offset(px, py), style = Stroke(1.dp.toPx()))
        drawCircle(Pal.AccentInk, radius = 2.5.dp.toPx(), center = Offset(px, py))
        drawCircle(Pal.Accent, radius = 3.dp.toPx(), center = Offset(cx, cy))
    }
}

// -------------------------------------------------------------------- Adjust

private class Parameter(
    val group: String, val label: String, val key: String,
    val range: ClosedFloatingPointRange<Float>,
    val read: (Adjustments) -> Float,
    val write: Adjustments.(Float) -> Adjustments
)

private val parameters = listOf(
    Parameter("Tone", "Exposure", "exposure", -2f..2f, Adjustments::exposure) { copy(exposure = it) },
    Parameter("Tone", "Contrast", "contrast", -1f..1f, Adjustments::contrast) { copy(contrast = it) },
    Parameter("Tone", "Highlights", "highlights", -1f..1f, Adjustments::highlights) { copy(highlights = it) },
    Parameter("Tone", "Shadows", "shadows", -1f..1f, Adjustments::shadows) { copy(shadows = it) },
    Parameter("Tone", "Whites", "whites", -1f..1f, Adjustments::whites) { copy(whites = it) },
    Parameter("Tone", "Blacks", "blacks", -1f..1f, Adjustments::blacks) { copy(blacks = it) },
    Parameter("Color", "Saturation", "saturation", -1f..1f, Adjustments::saturation) { copy(saturation = it) },
    Parameter("Color", "Temperature", "warmth", -1f..1f, Adjustments::warmth) { copy(warmth = it) },
    Parameter("Color", "Tint", "tint", -1f..1f, Adjustments::tint) { copy(tint = it) },
    Parameter("Color", "Shadow tint", "shadowTint", -1f..1f, Adjustments::shadowTint) { copy(shadowTint = it) },
    Parameter("Color", "Highlight tint", "highlightTint", -1f..1f, Adjustments::highlightTint) { copy(highlightTint = it) },
    Parameter("Finish", "Fade", "fade", 0f..1f, Adjustments::fade) { copy(fade = it) },
    Parameter("Finish", "Vignette", "vignette", 0f..1f, Adjustments::vignette) { copy(vignette = it) },
    Parameter("Finish", "Grain", "grain", 0f..1f, Adjustments::grain) { copy(grain = it) },
    Parameter("Finish", "Sharpness", "sharpness", -1f..1f, Adjustments::sharpness) { copy(sharpness = it) },
    Parameter("Finish", "Bloom", "bloom", 0f..1f, Adjustments::bloom) { copy(bloom = it) },
    Parameter("Finish", "Halation", "halation", 0f..1f, Adjustments::halation) { copy(halation = it) },
    Parameter("Retouch", "Skin smooth", "skinSmooth", 0f..1f, Adjustments::skinSmooth) { copy(skinSmooth = it) },
    Parameter("Retouch", "Background dim", "backgroundDim", 0f..1f, Adjustments::backgroundDim) { copy(backgroundDim = it) },
)

@Composable
private fun AdjustPanel(state: EditorUiState, viewModel: EditorViewModel) {
    val prefs = LocalContext.current.getSharedPreferences("tools", 0)
    var favorites by remember { mutableStateOf(prefs.getStringSet("stars", emptySet()).orEmpty()) }
    var recent by remember { mutableStateOf(prefs.getString("recent", "").orEmpty().split(",").filter { it.isNotBlank() }) }
    var group by rememberSaveable { mutableStateOf("Tone") }
    var selected by rememberSaveable { mutableStateOf("exposure") }
    val available = when (group) {
        "Favorites" -> parameters.filter { it.key in favorites }
        "Recent" -> recent.mapNotNull { key -> parameters.find { it.key == key } }
        else -> parameters.filter { it.group == group }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Tone", "Color", "Curves", "Mixer", "Finish", "Retouch", "Favorites", "Recent", "Auto").forEach { name ->
                PillChip(name, group == name, onClick = { group = name })
            }
        }
        when (group) {
            "Auto" -> Box(Modifier.fillMaxWidth().height(370.dp)) { AutoPanel(state, viewModel) }
            "Curves" -> {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            MicroLabel("TONE CURVE")
            Spacer(Modifier.weight(1f))
            SmallTextAction("RESET") { viewModel.resetCurve() }
        }
        CurveEditor(
            curve = state.curve,
            onChange = viewModel::setCurve,
            modifier = Modifier.fillMaxWidth().height(150.dp).padding(vertical = 4.dp)
        )
            }
            "Mixer" -> {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            MicroLabel("HSL · COLOR MIXER")
            Spacer(Modifier.weight(1f))
            SmallTextAction("RESET") { viewModel.resetHsl() }
        }
        HslEditor(state = state, viewModel = viewModel)
        Spacer(Modifier.height(12.dp))
            }
            else -> {
                val p = available.find { it.key == selected } ?: available.firstOrNull()
                if (p == null) {
                    Text(
                        if (group == "Recent") "Select an adjustment to see it here."
                        else "Long press an adjustment name to add it to Favorites.",
                        Modifier.padding(16.dp), color = Pal.TextDim
                    )
                    return@Column
                }
                androidx.compose.runtime.key(group) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        available.forEach { item ->
                            Text(item.label + (if (item.key in favorites) " ★" else "") + if (item.read(state.adjustments) != 0f) " •" else "",
                                Modifier.favoriteGesture(item.key in favorites, {
                                    favorites = if (item.key in favorites) favorites - item.key else favorites + item.key
                                    prefs.edit { putStringSet("stars", favorites) }
                                }) {
                                    selected = item.key
                                    recent = (listOf(selected) + recent).distinct().take(8)
                                    prefs.edit { putString("recent", recent.joinToString(",")) }
                                }.padding(vertical = 12.dp),
                                color = if (item == p) Pal.Accent else Pal.TextDim,
                                style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                val value = p.read(state.adjustments)
                val scale = if (p.key == "exposure") 1f else 100f
                fun change(v: Float) = viewModel.updateAdjustments("adj." + p.key) { p.write.invoke(it, v) }
                var editing by remember(p) { mutableStateOf(false) }
                ValueSlider(label = p.label, value = value, range = p.range, onChange = { change(it) },
                    format = { if (scale == 1f) String.format(Locale.US, "%+.2f EV", it) else signedPercent(it) }, defaultValue = 0f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val pinned = p.key in favorites
                    IconButton(onClick = {
                        favorites = if (pinned) favorites - p.key else favorites + p.key
                        prefs.edit { putStringSet("stars", favorites) }
                    }) {
                        Text(if (pinned) "★" else "☆", Modifier.semantics { contentDescription = if (pinned) "Remove " + p.label + " from favorites" else "Add " + p.label + " to favorites" }, color = Pal.Accent, fontSize = 21.sp)
                    }
                    TextButton(onClick = { editing = true }) { Text("Enter value", color = Pal.Text) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { change(0f) }) { Text("Reset", color = Pal.Accent) }
                }
                if (group == "Color") TextButton(onClick = viewModel::autoWhiteBalance) { Text("Auto white balance", color = Pal.Accent) }
                if (group in listOf("Tone", "Color", "Finish", "Retouch")) {
                    TextButton(onClick = {
                        viewModel.updateAdjustments("reset." + group) { a -> available.fold(a) { acc, item -> item.write.invoke(acc, 0f) } }
                    }) { Text("Reset " + group.lowercase(), color = Pal.TextDim) }
                }
                if (editing) {
                    var input by remember { mutableStateOf(String.format(Locale.US, "%.2f", value * scale)) }
                    val number = input.trim().replace(',', '.').toFloatOrNull()?.div(scale)?.takeIf { it in p.range }
                    AlertDialog(onDismissRequest = { editing = false },
                        title = { Text(p.label + if (scale == 1f) " (EV)" else " (%)") },
                        text = { OutlinedTextField(input, { input = it }, singleLine = true, isError = number == null,
                            label = { Text("${p.range.start * scale} to ${p.range.endInclusive * scale}") }) },
                        confirmButton = { TextButton(enabled = number != null, onClick = { number?.let { change(it) }; editing = false }) { Text("Apply") } },
                        dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } })
                }
            }
        }
    }
}

@Composable
private fun SmallTextAction(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = Pal.Accent,
        modifier = Modifier
            .clip(RoundedCornerShape(100))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
private fun CurveEditor(
    curve: ToneCurve,
    onChange: (ToneCurve) -> Unit,
    modifier: Modifier = Modifier
) {
    val curveNow by rememberUpdatedState(curve)
    val changeNow by rememberUpdatedState(onChange)
    var activeIndex by remember { mutableIntStateOf(-1) }
    val xs = remember { floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f) }
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Pal.Surface2)
            .border(1.dp, Pal.Line, RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos ->
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        var best = 0
                        var bestDist = Float.MAX_VALUE
                        for (i in xs.indices) {
                            val nx = xs[i]
                            val ny = 1f - curveNow.points[i]
                            val d = kotlin.math.hypot(pos.x - nx * w, pos.y - ny * h)
                            if (d < bestDist) { bestDist = d; best = i }
                        }
                        activeIndex = best
                        changeNow(curveNow.withPoint(best, 1f - (pos.y / h)))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        if (activeIndex in xs.indices) {
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            changeNow(curveNow.withPoint(activeIndex, 1f - (change.position.y / h)))
                        }
                    },
                    onDragEnd = { activeIndex = -1 },
                    onDragCancel = { activeIndex = -1 }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        for (i in 1..3) {
            drawLine(Pal.Line.copy(alpha = 0.6f), Offset(w * i / 4f, 0f), Offset(w * i / 4f, h), 1f)
            drawLine(Pal.Line.copy(alpha = 0.6f), Offset(0f, h * i / 4f), Offset(w, h * i / 4f), 1f)
        }
        drawLine(Pal.Line, Offset(0f, h), Offset(w, 0f), 1f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        val path = Path()
        for (i in 0..48) {
            val x = i / 48f
            val y = curve.evaluate(x)
            val px = x * w
            val py = (1f - y) * h
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(path, Pal.Accent, style = Stroke(2.5.dp.toPx()))
        for (i in 0..4) {
            val px = xs[i] * w
            val py = (1f - curve.points[i]) * h
            drawCircle(Pal.Bg, radius = 7.dp.toPx(), center = Offset(px, py))
            drawCircle(if (activeIndex == i) Pal.Accent else Color.White, radius = 5.dp.toPx(), center = Offset(px, py))
        }
    }
}

@Composable
private fun HslEditor(state: EditorUiState, viewModel: EditorViewModel) {
    var band by rememberSaveable { mutableIntStateOf(0) }
    val hsl = state.hsl
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(HslSettings.BandLabels.indices.toList()) { index ->
            PillChip(HslSettings.BandLabels[index], band == index, onClick = { band = index })
        }
    }
    Spacer(Modifier.height(4.dp))
    ValueSlider(
        label = "Hue",
        value = hsl.hue[band],
        range = -1f..1f,
        onChange = { viewModel.setHsl(hsl.withHue(band, it), "hsl.hue.$band") },
        format = ::signedPercent
    )
    ValueSlider(
        label = "Saturation",
        value = hsl.saturation[band],
        range = -1f..1f,
        onChange = { viewModel.setHsl(hsl.withSaturation(band, it), "hsl.sat.$band") },
        format = ::signedPercent
    )
    ValueSlider(
        label = "Luminance",
        value = hsl.luminance[band],
        range = -1f..1f,
        onChange = { viewModel.setHsl(hsl.withLuminance(band, it), "hsl.lum.$band") },
        format = ::signedPercent
    )
}

// -------------------------------------------------------------------- Looks

@Composable
private fun compactLookGrid(): Boolean {
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    return with(androidx.compose.ui.platform.LocalDensity.current) { window.height.toDp() < 480.dp }
}

@Composable
private fun LooksPanel(
    state: EditorUiState,
    viewModel: EditorViewModel,
    onImportLut: () -> Unit
) {
    var seriesName by rememberSaveable {
        mutableStateOf(
            if (state.look.id != Looks.Original.id) state.look.series.name
            else LookSeries.Cinema.name
        )
    }
    val prefs = LocalContext.current.getSharedPreferences("tools", 0)
    var recent by remember { mutableStateOf(prefs.getString("looks", "").orEmpty().split(",").filter { it.isNotBlank() }) }
    LaunchedEffect(state.look.id) {
        if (state.look.id != Looks.Original.id) {
            recent = (listOf(state.look.id) + recent).distinct().take(10)
            prefs.edit { putString("looks", recent.joinToString(",")) }
        }
    }
    val isMine = seriesName == "MINE"
    val isRecent = seriesName == "RECENT"
    val series = if (isMine || isRecent) null else runCatching { LookSeries.valueOf(seriesName) }.getOrDefault(LookSeries.Cinema)
    var presetDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        Column(Modifier.padding(horizontal = 18.dp)) {

            if (state.look.id != Looks.Original.id && series != LookSeries.Lut) {
                Spacer(Modifier.height(2.dp))
                ValueSlider(
                    label = "Look strength",
                    value = state.lookStrength,
                    range = 0f..1f,
                    onChange = viewModel::setLookStrength,
                    format = ::percent,
                    defaultValue = 1f
                )
            }
            if (state.lut != null && (series == LookSeries.Lut || state.look.id == Looks.Original.id)) {
                Spacer(Modifier.height(2.dp))
                ValueSlider(
                    label = "LUT strength · ${state.lutName ?: "3D LUT"}",
                    value = state.lutStrength,
                    range = 0f..1f,
                    onChange = viewModel::setLutStrength,
                    format = ::percent,
                    defaultValue = 1f
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { PillChip("No look", false, onClick = { viewModel.setLook(Looks.Original) }) }
            item { PillChip("My Looks", isMine, onClick = { seriesName = "MINE" }) }
            if (recent.isNotEmpty()) item { PillChip("Recent", isRecent, onClick = { seriesName = "RECENT" }) }
            items(LookSeries.entries) { s ->
                PillChip(s.label, selected = s == series, onClick = { seriesName = s.name })
            }
        }
        Spacer(Modifier.height(8.dp))
        if (!isMine && series != LookSeries.Favourites && !compactLookGrid()) {
            Text("Long press to favorite", color = Pal.TextDim, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 18.dp, bottom = 6.dp))
        }
        when (series) {
            null -> if (isRecent) {
                LookGrid(recent.mapNotNull { id -> Looks.all.find { it.id == id } }, state, viewModel)
            } else MyPresetsGrid(state, viewModel) { presetName = ""; presetDialog = true }
            LookSeries.Favourites -> FavouritesGrid(state, viewModel)
            LookSeries.Lut -> LutGrid(state, viewModel, onImportLut)
            else -> LookGrid(Looks.forSeries(series), state, viewModel)
        }
    }
    if (presetDialog) {
        var includeLight by remember { mutableStateOf(state.light.enabled) }
        var includeStudio by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { presetDialog = false },
            containerColor = Pal.Surface2,
            titleContentColor = Pal.Text,
            title = { Text("Build film recipe") },
            text = {
                Column {
                    Text(
                        "Save the current film look, adjustments, curve and color mix. Crop, LUT and brush strokes stay with the photo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Pal.TextDim
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(includeStudio, { includeStudio = it })
                        Text("Studio effects", color = Pal.Text)
                    }
                    if (state.light.enabled) Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(includeLight, { includeLight = it })
                        Text("Portrait lighting", color = Pal.Text)
                    }
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it.take(32) },
                        label = { Text("Recipe name") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.savePreset(presetName, includeLight, includeStudio)
                        presetDialog = false
                    },
                    enabled = presetName.isNotBlank()
                ) { Text("Save", color = Pal.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { presetDialog = false }) { Text("Cancel", color = Pal.TextDim) }
            }
        )
    }
}

@Composable
private fun MyPresetsGrid(
    state: EditorUiState,
    viewModel: EditorViewModel,
    onSaveClick: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            MonoLabel(
                text = if (state.customPresets.isEmpty()) "FILM RECIPES"
                else "${state.customPresets.size} RECIPES",
                color = Pal.TextDim
            )
            Spacer(Modifier.weight(1f))
            PillChip("Build recipe", true, onClick = onSaveClick)
        }
        Spacer(Modifier.height(8.dp))
        if (state.customPresets.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = "Tune a photo, then save your recipe here to reuse it on other images.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Pal.TextDim,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.customPresets, key = { it.id }) { preset ->
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(Pal.Surface2)
                            .border(1.dp, Pal.Line, shape)
                            .clickable { viewModel.applyPreset(preset.id) }
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = preset.name.uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = Pal.Text,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "×",
                                style = MaterialTheme.typography.titleMedium,
                                color = Pal.Danger,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { viewModel.deletePreset(preset.id) }
                                    .padding(horizontal = 4.dp)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        MonoLabel(
                            text = buildString {
                                append(preset.lookId.substringAfterLast('.').uppercase())
                                if (preset.light.enabled) append(" · LIGHT")
                                if (!preset.curve.isIdentity) append(" · CURVE")
                                if (!preset.hsl.isIdentity) append(" · HSL")
                                if (!preset.studio.isNeutral) append(" · STUDIO")
                            },
                            color = Pal.Accent,
                            size = 8.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LookGrid(looks: List<Look>, state: EditorUiState, viewModel: EditorViewModel) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(looks, key = { it.id }) { look ->
            LookCard(
                look = look,
                thumb = state.thumbs[look.id],
                selected = state.look.id == look.id,
                favourite = look.id in state.favouriteLooks,
                onSelect = { viewModel.setLook(look) },
                onFavourite = { viewModel.toggleFavouriteLook(look.id) }
            )
        }
    }
}

@Composable
private fun FavouritesGrid(state: EditorUiState, viewModel: EditorViewModel) {
    val favLooks = Looks.all.filter { it.id in state.favouriteLooks }
    val favLuts = state.savedLuts.filter { it.id in state.favouriteLuts }
    if (favLooks.isEmpty() && favLuts.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "Long press any look or LUT to add it here.",
                style = MaterialTheme.typography.bodySmall,
                color = Pal.TextDim,
                textAlign = TextAlign.Center
            )
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(favLooks, key = { it.id }) { look ->
            LookCard(
                look = look,
                thumb = state.thumbs[look.id],
                selected = state.look.id == look.id,
                favourite = true,
                onSelect = { viewModel.setLook(look) },
                onFavourite = { viewModel.toggleFavouriteLook(look.id) }
            )
        }
        items(favLuts, key = { it.id }) { entry ->
            LutCard(
                entry = entry,
                thumb = state.lutThumbs[entry.id],
                selected = state.lutName == entry.name,
                favourite = true,
                onSelect = { viewModel.selectSavedLut(entry) },
                onFavourite = { viewModel.toggleFavouriteLut(entry.id) }
            )
        }
    }
}

@Composable
private fun LutGrid(state: EditorUiState, viewModel: EditorViewModel, onImportLut: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonoLabel(
                text = if (state.savedLuts.isEmpty()) "NO .CUBE FILES FOUND"
                else "${state.savedLuts.size} LUTs AVAILABLE",
                color = Pal.TextDim
            )
            Spacer(Modifier.weight(1f))
            if (state.lut != null) {
                PillChip("Remove", false, onClick = viewModel::clearLut)
                Spacer(Modifier.width(6.dp))
            }
            PillChip("Import .cube", true, onClick = onImportLut)
        }
        Spacer(Modifier.height(8.dp))
        if (state.savedLuts.isEmpty()) {
            Text(
                text = "Add 3D .cube LUTs from your device, or place files in Download/LUTs. They stay private to this device.",
                style = MaterialTheme.typography.bodySmall,
                color = Pal.TextDim
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.savedLuts, key = { it.id }) { entry ->
                    LutCard(
                        entry = entry,
                        thumb = state.lutThumbs[entry.id],
                        selected = state.lutName == entry.name,
                        favourite = entry.id in state.favouriteLuts,
                        onSelect = { viewModel.selectSavedLut(entry) },
                        onFavourite = { viewModel.toggleFavouriteLut(entry.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LookCard(
    look: Look,
    thumb: Bitmap?,
    selected: Boolean,
    favourite: Boolean,
    onSelect: () -> Unit,
    onFavourite: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Pal.Surface2)
            .border(1.5.dp, if (selected) Pal.Accent else Pal.Line, shape)
            .favoriteGesture(favourite, onFavourite, onSelect)
            .padding(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (compactLookGrid()) 44.dp else 72.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Pal.Bg)
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = look.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            FavouriteBadge(favourite, Modifier.align(Alignment.TopEnd).padding(4.dp))
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(100))
                        .background(Pal.Accent)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("ON", style = MaterialTheme.typography.labelSmall, color = Pal.AccentInk, fontSize = 7.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = look.name.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) Pal.Accent else Pal.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = look.note,
            style = MaterialTheme.typography.bodySmall,
            color = Pal.TextDim,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontSize = 10.5.sp,
            lineHeight = 13.sp
        )
    }
}

@Composable
private fun LutCard(
    entry: LutFileEntry,
    thumb: Bitmap?,
    selected: Boolean,
    favourite: Boolean,
    onSelect: () -> Unit,
    onFavourite: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Pal.Surface2)
            .border(1.5.dp, if (selected) Pal.Accent else Pal.Line, shape)
            .favoriteGesture(favourite, onFavourite, onSelect)
            .padding(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (compactLookGrid()) 44.dp else 72.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Pal.Surface3)
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = "CUBE",
                    style = MaterialTheme.typography.labelSmall,
                    color = Pal.TextDim,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            FavouriteBadge(favourite, Modifier.align(Alignment.TopEnd).padding(4.dp))
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(100))
                        .background(Pal.Accent)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("ON", style = MaterialTheme.typography.labelSmall, color = Pal.AccentInk, fontSize = 7.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = entry.name.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) Pal.Accent else Pal.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun Modifier.favoriteGesture(pinned: Boolean, toggle: () -> Unit, select: () -> Unit): Modifier {
    val feedback = LocalHapticFeedback.current
    return combinedClickable(
        onClick = select,
        onLongClickLabel = if (pinned) "Remove from favorites" else "Add to favorites",
        onLongClick = {
            feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            toggle()
        }
    )
}

@Composable
private fun FavouriteBadge(favourite: Boolean, modifier: Modifier = Modifier) {
    androidx.compose.animation.AnimatedVisibility(
        visible = favourite, modifier = modifier,
        enter = androidx.compose.animation.scaleIn() + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.scaleOut() + androidx.compose.animation.fadeOut()
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = .68f))
            .semantics { contentDescription = "In favorites" }, contentAlignment = Alignment.Center) {
            Text("★", color = Pal.Accent, fontSize = 16.sp)
        }
    }
}
// -------------------------------------------------------------------- Crop

@Composable
private fun CropPanel(state: EditorUiState, viewModel: EditorViewModel) {
    val crop = state.crop
    val lock = crop.aspectLock
    val source = state.source
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        PanelHeader(
            title = "Crop & straighten",
            subtitle = "Drag the handles above, or drag inside the frame to move it."
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PillChip("Free", abs(lock) < 0.01f, onClick = { viewModel.setCropAspect(0f) })
            PillChip("Orig", lock < -0.5f, onClick = { viewModel.setCropAspect(-1f) })
            PillChip("1:1", abs(lock - 1f) < 0.02f, onClick = { viewModel.setCropAspect(1f) })
            PillChip("4:5", abs(lock - 0.8f) < 0.02f, onClick = { viewModel.setCropAspect(0.8f) })
            PillChip("2:3", abs(lock - 0.6667f) < 0.02f, onClick = { viewModel.setCropAspect(0.6667f) })
            PillChip("3:2", abs(lock - 1.5f) < 0.02f, onClick = { viewModel.setCropAspect(1.5f) })
            PillChip("4:3", abs(lock - 1.3333f) < 0.02f, onClick = { viewModel.setCropAspect(1.3333f) })
            PillChip("16:9", abs(lock - 1.7778f) < 0.03f, onClick = { viewModel.setCropAspect(1.7778f) })
            PillChip("9:16", abs(lock - 0.5625f) < 0.02f, onClick = { viewModel.setCropAspect(0.5625f) })
        }
        Spacer(Modifier.height(4.dp))
        ValueSlider(
            label = "Straighten",
            value = crop.straighten,
            range = -45f..45f,
            onChange = viewModel::setCropStraighten,
            format = { String.format(Locale.US, "%+.1f°", it) },
            defaultValue = 0f
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnatejButton("Rotate 90°", viewModel::rotate90, Modifier.weight(1f), compact = true, filled = false)
            AnatejButton("Flip", viewModel::flipHorizontal, Modifier.weight(1f), compact = true, filled = false)
            AnatejButton("Reset", viewModel::resetCrop, Modifier.weight(1f), compact = true, filled = false)
        }
        if (source != null) {
            Spacer(Modifier.height(6.dp))
            MonoLabel(
                "CROP ${(crop.width * source.width).roundToInt()} × ${(crop.height * source.height).roundToInt()}" +
                    if (abs(crop.straighten) > 0.05f) " · STRAIGHTEN ${String.format(Locale.US, "%+.1f°", crop.straighten)}" else "",
                color = Pal.TextDim
            )
        }
    }
}

// -------------------------------------------------------------------- Square

@Composable
private fun SquarePanel(state: EditorUiState, viewModel: EditorViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        PanelHeader(
            title = "Square fit",
            subtitle = "Fit the whole frame into a 1:1 post with styled bars.",
            trailing = { AnatejSwitch(checked = state.squarePic, onCheckedChange = viewModel::setSquarePic) }
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillChip("Blur", state.squareBgStyle == SquareBgStyle.Blur, onClick = { viewModel.setSquareBgStyle(SquareBgStyle.Blur) })
            PillChip("Black", state.squareBgStyle == SquareBgStyle.Black, onClick = { viewModel.setSquareBgStyle(SquareBgStyle.Black) })
            PillChip("White", state.squareBgStyle == SquareBgStyle.White, onClick = { viewModel.setSquareBgStyle(SquareBgStyle.White) })
        }
        if (state.squareBgStyle == SquareBgStyle.Blur) {
            Spacer(Modifier.height(2.dp))
            ValueSlider(
                label = "Background blur",
                value = state.squareBlur,
                range = 0.15f..1f,
                onChange = viewModel::setSquareBlur,
                format = { "${(((it - 0.15f) / 0.85f) * 100).roundToInt()}%" },
                enabled = state.squarePic,
                defaultValue = 0.75f
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "The full photo stays sharp in the centre while the matching fill softens the empty sides. Export bakes the square.",
            style = MaterialTheme.typography.bodySmall,
            color = Pal.TextDim
        )
    }
}

private fun signedPercent(value: Float): String {
    val n = (value * 100).roundToInt()
    return if (n > 0) "+$n%" else "$n%"
}

private fun percent(value: Float): String = "${(value * 100).roundToInt()}%"
