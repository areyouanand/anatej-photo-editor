package com.anatej.photo

import androidx.compose.runtime.mutableIntStateOf
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anatej.photo.data.SettingsStore
import com.anatej.photo.ui.components.SourceSheet
import com.anatej.photo.ui.editor.EditorScreen
import com.anatej.photo.ui.editor.EditorViewModel
import com.anatej.photo.ui.home.HomeScreen
import com.anatej.photo.ui.library.LibraryScreen
import com.anatej.photo.ui.settings.SettingsScreen
import com.anatej.photo.ui.theme.AnatejTheme

@Composable
fun AnatejApp(pendingUri: MutableState<Uri?>? = null) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }

    var scanOnImport by remember { mutableStateOf(settings.scanOnImport) }
    var subjectMasking by remember { mutableStateOf(settings.subjectMasking) }
    var exportQuality by remember { mutableIntStateOf(settings.exportQuality) }
    var preserveExif by remember { mutableStateOf(settings.preserveExif) }
    var exportFormat by remember { mutableStateOf(settings.exportFormat) }
    var exportMaxDim by remember { mutableIntStateOf(settings.exportMaxDim) }
    var watermarkEnabled by remember { mutableStateOf(settings.watermarkEnabled) }
    var watermarkText by remember { mutableStateOf(settings.watermarkText) }

    var screen by rememberSaveable { mutableStateOf("home") }
    var returnScreen by rememberSaveable { mutableStateOf("home") }
    var showSources by rememberSaveable { mutableStateOf(false) }
    var sessionName by rememberSaveable { mutableStateOf("") }

    val viewModel: EditorViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(pendingUri?.value) {
        val uri = pendingUri?.value ?: return@LaunchedEffect
        pendingUri.value = null
        viewModel.loadPhoto(uri, scanOnImport, subjectMasking)
        screen = "editor"
    }

    val acceptUri: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            viewModel.loadPhoto(uri, scanOnImport, subjectMasking)
            screen = "editor"
        }
        showSources = false
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        acceptUri(uri)
    }
    val filesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        acceptUri(uri)
    }

    val openSettings: () -> Unit = {
        scanOnImport = settings.scanOnImport
        subjectMasking = settings.subjectMasking
        exportQuality = settings.exportQuality
        exportFormat = settings.exportFormat
        exportMaxDim = settings.exportMaxDim
        watermarkEnabled = settings.watermarkEnabled
        watermarkText = settings.watermarkText
        preserveExif = settings.preserveExif
        returnScreen = screen
        screen = "settings"
    }

    AnatejTheme {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = screen,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(110)) },
                label = "screen"
            ) { target ->
                when (target) {
                    "editor" -> EditorScreen(
                        viewModel = viewModel,
                        state = state,
                        onBack = {
                            sessionName = if (state.source != null) state.photoName else ""
                            screen = "home"
                        },
                        onOpenPhoto = { showSources = true }
                    )

                    "library" -> LibraryScreen(
                        onBack = { screen = "home" },
                        onPick = { uri ->
                            viewModel.loadPhoto(uri, scanOnImport, subjectMasking)
                            screen = "editor"
                        },
                        batchProgress = state.batchProgress ?: state.message?.takeIf { it.startsWith("Batch export") },
                        retryBatch = if (state.failedBatchCount > 0 && state.batchProgress == null) viewModel::retryBatch else null,
                        recipeName = state.photoName.takeIf { state.source != null },
                        onBatchExport = { uris, groups -> viewModel.batchExport(uris, groups) }
                    )

                    "settings" -> SettingsScreen(
                        scanOnImport = scanOnImport,
                        onScanOnImportChange = { value ->
                            scanOnImport = value
                            settings.scanOnImport = value
                        },
                        subjectMasking = subjectMasking,
                        onSubjectMaskingChange = { value ->
                            subjectMasking = value
                            settings.subjectMasking = value
                        },
                        exportQuality = exportQuality,
                        onExportQualityChange = { value ->
                            exportQuality = value
                            settings.exportQuality = value
                        },
                        preserveExif = preserveExif,
                        onPreserveExifChange = { value ->
                            preserveExif = value
                            settings.preserveExif = value
                        },
                        exportFormat = exportFormat,
                        onExportFormatChange = { value ->
                            exportFormat = value
                            settings.exportFormat = value
                        },
                        exportMaxDim = exportMaxDim,
                        onExportMaxDimChange = { value ->
                            exportMaxDim = value
                            settings.exportMaxDim = value
                        },
                        watermarkEnabled = watermarkEnabled,
                        onWatermarkEnabledChange = { value ->
                            watermarkEnabled = value
                            settings.watermarkEnabled = value
                        },
                        watermarkText = watermarkText,
                        onWatermarkTextChange = { value ->
                            watermarkText = value
                            settings.watermarkText = value
                        },
                        onBack = { screen = returnScreen },
                        onRestoreDefaults = {
                            settings.restoreDefaults()
                            scanOnImport = settings.scanOnImport
                            subjectMasking = settings.subjectMasking
                            exportQuality = settings.exportQuality
                            preserveExif = settings.preserveExif
                            exportFormat = settings.exportFormat
                            exportMaxDim = settings.exportMaxDim
                            watermarkEnabled = settings.watermarkEnabled
                            watermarkText = settings.watermarkText
                            viewModel.reloadFromSettings()
                        }
                    )

                    else -> HomeScreen(
                        onProject = { viewModel.resumeProject(it); screen = "editor" },
                        hasSession = state.source != null || state.hasSavedSession,
                        sessionName = if (state.source != null) state.photoName
                        else (state.savedSessionName ?: sessionName),
                        onOpenPhoto = { showSources = true },
                        onResume = {
                            if (state.source != null) {
                                screen = "editor"
                            } else {
                                viewModel.resumeSession()
                                screen = "editor"
                            }
                        },
                        onOpenSettings = openSettings,
                        onOpenLibrary = { screen = "library" }
                    )
                }
            }

            if (showSources) {
                SourceSheet(
                    onDismiss = { showSources = false },
                    onLibrary = {
                        showSources = false
                        screen = "library"
                    },
                    onFiles = { filesPicker.launch(arrayOf("image/*")) },
                    onPhotoPicker = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                )
            }
        }
    }

    BackHandler(enabled = showSources || (screen != "home" && screen != "editor")) {
        when {
            showSources -> showSources = false
            screen == "settings" -> screen = returnScreen
            screen == "library" -> screen = "home"
            screen == "editor" -> Unit
        }
    }
}
