package com.anatej.photo.ui.home

import androidx.core.net.toUri
import android.util.Size
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anatej.photo.data.ProjectStore
import com.anatej.photo.ui.components.*
import com.anatej.photo.ui.theme.Pal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
    hasSession: Boolean,
    sessionName: String,
    onProject: (ProjectStore.SavedSession) -> Unit,
    onOpenPhoto: () -> Unit,
    onResume: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLibrary: () -> Unit
) {
    val context = LocalContext.current
    val projects by produceState<List<ProjectStore.SavedSession>?>(null, sessionName) {
        value = withContext(Dispatchers.IO) { ProjectStore(context).projects() }
    }
    AnatejBackdrop {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(148.dp),
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ApertureMark(Modifier.size(32.dp), animate = false)
                        Spacer(Modifier.width(12.dp))
                        Text("Anatej", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, color = Pal.Text)
                        IconButton(onOpenSettings) { Icon(Icons.Default.Settings, "Settings", tint = Pal.TextDim) }
                    }
                    Spacer(Modifier.height(28.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AnatejButton("Open photo", onOpenPhoto, Modifier.weight(1f))
                        AnatejButton("Library", onOpenLibrary, Modifier.weight(1f), filled = false)
                    }
                    Spacer(Modifier.height(32.dp))
                    Text("Recent projects", style = MaterialTheme.typography.titleLarge, color = Pal.Text)
                    Spacer(Modifier.height(6.dp))
                    Text("Edits stay on this device. Your originals stay intact.", style = MaterialTheme.typography.bodySmall, color = Pal.TextDim)
                }
            }
            if (projects?.isEmpty() == true) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.Surface)
                    .clickable { if (hasSession) onResume() else onOpenPhoto() }.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    ApertureMark(Modifier.size(64.dp), animate = false)
                    Spacer(Modifier.height(20.dp))
                    Text(if (hasSession) "Resume $sessionName" else "Open a photo to start editing", color = Pal.Text)
                }
            }
            items(projects.orEmpty(), key = { it.uri }) { project ->
                val thumbnail by produceState<android.graphics.Bitmap?>(null, project.uri) {
                    value = withContext(Dispatchers.IO) {
                        runCatching { context.contentResolver.loadThumbnail(project.uri.toUri(), Size(480, 480), null) }.getOrNull()
                    }
                }
                Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable { onProject(project) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1.15f).clip(RoundedCornerShape(12.dp)).background(Pal.Surface),
                        contentAlignment = Alignment.Center) {
                        thumbnail?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            ?: ApertureMark(Modifier.size(40.dp), animate = false)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(project.photoName, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Pal.Text)
                    Text("Resume draft", color = Pal.Accent, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
