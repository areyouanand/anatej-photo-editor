package com.anatej.photo.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.anatej.photo.data.ProjectStore
import com.anatej.photo.model.*

private val editGroups = listOf("Tone & finish", "Film look", "Curves & mixer", "Retouch", "Relight", "Frame", "Studio effects")
private fun Adjustments.pick(other: Adjustments, groups: Set<String>): Adjustments {
    val base = if ("Tone & finish" in groups) other else this
    val mask = if ("Retouch" in groups) other else this
    return base.copy(backgroundDim = mask.backgroundDim, skinSmooth = mask.skinSmooth)
}

internal fun EditorUiState.forBatch(groups: Set<String>): EditorUiState {
    val film = "Film look" in groups
    val frame = "Frame" in groups
    return copy(
        adjustments = Adjustments.Neutral.pick(adjustments, groups),
        look = if (film) look else Looks.Original, lut = if (film) lut else null,
        light = if ("Relight" in groups) light else PortraitLight(),
        crop = if (frame) crop else CropRect.Full, squarePic = frame && squarePic,
        curve = if ("Curves & mixer" in groups) curve else ToneCurve.Identity,
        hsl = if ("Curves & mixer" in groups) hsl else HslSettings(),
        studio = if ("Studio effects" in groups) studio else StudioRecipe()
    )
}

private fun ProjectStore.SavedSession.merge(other: ProjectStore.SavedSession, groups: Set<String>): ProjectStore.SavedSession {
    val film = if ("Film look" in groups) other else this
    val frame = if ("Frame" in groups) other else this
    val color = if ("Curves & mixer" in groups) other else this
    return copy(
        adjustments = adjustments.pick(other.adjustments, groups),
        lookId = film.lookId, lookStrength = film.lookStrength,
        lutKey = film.lutKey, lutName = film.lutName, lutStrength = film.lutStrength, hasLut = film.hasLut,
        curve = color.curve, hsl = color.hsl,
        crop = frame.crop, squarePic = frame.squarePic, squareBgStyle = frame.squareBgStyle,
        squareBlur = frame.squareBlur, orientation = frame.orientation,
        light = if ("Relight" in groups) other.light else light,
        studio = if ("Studio effects" in groups) other.studio else studio
    )
}

@Composable
fun GroupDialog(title: String, confirm: String, dismiss: () -> Unit, apply: (Set<String>) -> Unit) {
    var groups by remember { mutableStateOf(editGroups.take(3).toSet()) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for (name in editGroups) {
                val checked = name in groups
                Row(Modifier.fillMaxWidth().clickable {
                    groups = if (checked) groups - name else groups + name
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, null)
                    Spacer(Modifier.width(12.dp))
                    Text(name)
                }
            }
        }
    }, confirmButton = {
        TextButton({ apply(groups) }, enabled = groups.isNotEmpty()) { Text(confirm) }
    }, dismissButton = { TextButton(dismiss) { Text("Cancel") } })
}

@Composable
fun ProjectActions(state: EditorUiState, viewModel: EditorViewModel) {
    val context = LocalContext.current
    val store = remember { ProjectStore(context) }
    var open by remember { mutableStateOf(false) }
    var paste by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(viewModel.copiedSession) }
    TextButton({ open = true }, enabled = state.source != null) { Text("History, versions & copy edits") }
    if (!open) return
    val current = viewModel.currentSession() ?: return
    if (paste) {
        GroupDialog("Paste from ${copied?.photoName}", "Paste", { paste = false }) { groups ->
            copied?.let { viewModel.pasteSession(current.merge(it, groups)) }
            paste = false
            open = false
        }
        return
    }
    var generation by remember { mutableIntStateOf(0) }
    val versions = remember(current.uri, generation) { store.versions(current.uri) }
    AlertDialog(onDismissRequest = { open = false }, title = { Text("Edit history") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row {
                TextButton({
                    copied = current
                    viewModel.copiedSession = current
                }) { Text("Copy edits") }
                TextButton({ paste = true }, enabled = copied != null) { Text("Paste…") }
            }
            copied?.let { Text("Copied from ${it.photoName}", style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(name, { name = it.take(48) }, singleLine = true, label = { Text("Version name") })
            TextButton({
                store.saveVersion(current, name.trim())
                generation++
                name = ""
            }, enabled = name.isNotBlank()) { Text("Save version") }
            for ((label, version) in versions) {
                TextButton({ viewModel.pasteSession(version); open = false }) { Text("Restore · $label") }
            }
            HorizontalDivider()
            Text("Recent changes", Modifier.padding(vertical = 12.dp))
            viewModel.historyLabels().forEachIndexed { index, label ->
                TextButton({ repeat(index + 1) { viewModel.undo() }; open = false }) { Text("Undo through $label") }
            }
        }
    }, confirmButton = { TextButton({ open = false }) { Text("Done") } })
}
