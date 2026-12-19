package com.anatej.photo.ui.editor

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.anatej.photo.data.SettingsStore
import com.anatej.photo.engine.UltraHdr
import com.anatej.photo.model.EditorUiState
import com.anatej.photo.ui.components.AnatejButton
import com.anatej.photo.ui.components.AnatejSwitch
import com.anatej.photo.ui.components.PillChip
import com.anatej.photo.ui.components.ValueSlider
import com.anatej.photo.ui.theme.Pal
import kotlin.math.roundToInt

@Composable
internal fun StudioExport(state: EditorUiState, viewModel: EditorViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings = remember(context) { SettingsStore(context) }
    val formats = if (UltraHdr.isSupported) listOf("JPEG", "PNG", "UltraHDR") else listOf("JPEG", "PNG")
    var format by rememberSaveable { mutableStateOf(settings.exportFormat.takeIf { it in formats } ?: "JPEG") }
    var limit by rememberSaveable { mutableIntStateOf(settings.exportMaxDim) }
    var quality by rememberSaveable { mutableIntStateOf(settings.exportQuality) }
    var watermark by rememberSaveable { mutableStateOf(settings.watermarkEnabled) }
    var caption by rememberSaveable { mutableStateOf(settings.watermarkText) }
    var exif by rememberSaveable { mutableStateOf(settings.preserveExif) }
    var saved by rememberSaveable { mutableStateOf<Uri?>(null) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var shareError by remember { mutableStateOf(false) }
    val source = state.source ?: return
    val original = viewModel.originalSize()
    val w = original?.width ?: source.width
    val h = original?.height ?: source.height
    val scale = if (limit == 0) 1f else minOf(1f, limit.toFloat() / maxOf(w, h))
    val scaledW = (w * scale).roundToInt().coerceAtLeast(1)
    val scaledH = (h * scale).roundToInt().coerceAtLeast(1)
    val crop = state.crop
    val width = ((scaledW * crop.right).roundToInt() - (scaledW * crop.left).roundToInt()).coerceAtLeast(1)
    val height = ((scaledH * crop.bottom).roundToInt() - (scaledH * crop.top).roundToInt()).coerceAtLeast(1)
    val side = maxOf(width, height)
    val dimensions = if (state.squarePic) "$side × $side" else "$width × $height"
    val busy = state.saving || state.sharing
    val uri = saved
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Pal.Surface,
        titleContentColor = Pal.Text,
        textContentColor = Pal.TextDim,
        title = { Text(if (uri == null) "Export photo" else "Copy saved") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("$dimensions px   ·   $format", color = Pal.Text, style = MaterialTheme.typography.titleMedium)
                Text("Pictures/Anatej")
                when {
                    uri != null -> if (shareError) Text("Unable to open the share menu.", color = Pal.Danger)
                    busy -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Pal.Accent)
                    else -> {
                        if (submitted) Text("Export did not finish. Check storage or try a smaller size.", color = Pal.Danger)
                        Text("File format", color = Pal.Text)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            formats.forEach { option ->
                                PillChip(option, format == option, onClick = { format = option })
                            }
                        }
                        Text("Long edge before cropping", color = Pal.Text)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0, 1080, 1600, 2048, 3000, 4096).forEach { size ->
                                PillChip(if (size == 0) "Original" else "$size", limit == size, onClick = { limit = size })
                            }
                        }
                        if (format != "PNG") ValueSlider(
                            label = "JPEG quality", value = quality.toFloat(), range = 70f..100f,
                            onChange = { quality = it.roundToInt() }, format = { "${it.roundToInt()}%" }
                        )
                        if (format != "UltraHDR") Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Keep camera details", Modifier.weight(1f), color = Pal.Text)
                            AnatejSwitch(checked = exif, onCheckedChange = { exif = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Watermark", Modifier.weight(1f), color = Pal.Text)
                            AnatejSwitch(checked = watermark, onCheckedChange = { watermark = it })
                        }
                        if (watermark) OutlinedTextField(
                            value = caption, onValueChange = { caption = it.take(48) }, singleLine = true,
                            label = { Text("Watermark text") }, isError = caption.isBlank()
                        )
                        Text("These choices become your export defaults.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            if (uri != null) {
                AnatejButton("Share", onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = if (format == "PNG") "image/png" else "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(Intent.createChooser(send, "Share photo")) }
                        .onSuccess { onDismiss() }.onFailure { shareError = true }
                }, compact = true)
            } else if (!busy) {
                AnatejButton(if (submitted) "Retry" else "Save copy", onClick = {
                    settings.exportMaxDim = limit
                    settings.exportQuality = quality
                    settings.exportFormat = format
                    settings.watermarkText = caption
                    settings.watermarkEnabled = watermark
                    settings.preserveExif = exif
                    submitted = true
                    viewModel.exportWithResult { saved = it }
                }, enabled = !watermark || caption.isNotBlank(), compact = true)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(when { uri != null -> "Done"; busy -> "Hide"; else -> "Cancel" }, color = Pal.Text)
            }
        }
    )
}
