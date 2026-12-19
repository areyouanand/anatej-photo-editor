package com.anatej.photo.ui.library

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anatej.photo.data.LibraryImage
import com.anatej.photo.data.PhotoLibrary
import com.anatej.photo.ui.components.AnatejBackdrop
import com.anatej.photo.ui.components.AnatejButton
import com.anatej.photo.ui.components.MonoLabel
import com.anatej.photo.ui.components.PillChip
import com.anatej.photo.ui.theme.Pal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LibraryScreen(
    onBack: () -> Unit,
    onPick: (Uri) -> Unit,
    batchProgress: String? = null,
    retryBatch: (() -> Unit)? = null,
    recipeName: String? = null,
    onBatchExport: (List<Uri>, Set<String>) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(PhotoLibrary.canRead(context)) }
    var images by remember { mutableStateOf<List<LibraryImage>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<Uri>() }

    var showGroups by remember { mutableStateOf(false) }
    if (showGroups) com.anatej.photo.ui.editor.GroupDialog(
        "Apply edits from $recipeName", "Export ${selected.size}", { showGroups = false }
    ) { groups ->
        onBatchExport(selected.toList(), groups)
        showGroups = false
        selecting = false
        selected.clear()
    }

    val openSystemSettings: () -> Unit = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = PhotoLibrary.canRead(context)
        refreshKey++
    }

    LaunchedEffect(granted, refreshKey) {
        if (!granted) {
            loaded = false
            return@LaunchedEffect
        }
        loaded = false
        images = PhotoLibrary.load(context)
        loaded = true
    }

    AnatejBackdrop {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Pal.Text)
                }
                Column(Modifier.weight(1f).padding(start = 2.dp)) {
                    Text("Photo library", style = MaterialTheme.typography.titleLarge, color = Pal.Text)
                    MonoLabel(if (granted) "${images.size} PHOTOS ON DEVICE" else "LOCAL ACCESS", color = Pal.TextDim)
                }
                if (granted) {
                    if (selecting) {
                        PillChip("Cancel", false, onClick = { selecting = false; selected.clear() })
                    } else {
                        Spacer(Modifier.width(6.dp))
                        if (recipeName != null && batchProgress?.startsWith("Exporting") != true) PillChip("Batch", false, onClick = { selecting = true })
                    }
                    Spacer(Modifier.width(6.dp))
                    PillChip("Refresh", false, onClick = { refreshKey++ })
                }
            }

            if (!granted) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(30.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    MonoLabel("PRIVATE BY DESIGN", color = Pal.Accent)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Browse your photos here.",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Pal.Text,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Anatej reads thumbnails from Android's local media index. Nothing is uploaded and no cloud provider is contacted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Pal.TextDim,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(20.dp))
                    AnatejButton("Allow library access", { permissionLauncher.launch(PhotoLibrary.requiredPermissions()) })
                    Spacer(Modifier.height(10.dp))
                    PillChip("Open system settings", false, onClick = openSystemSettings)
                }
            } else if (!loaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Pal.Accent, strokeWidth = 2.dp, modifier = Modifier.size(32.dp))
                }
            } else if (images.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    MonoLabel("NO PHOTOS FOUND", color = Pal.Accent)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "The local library is empty, or Android only granted access to selected photos.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Pal.TextDim,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    AnatejButton("Allow more photos", { permissionLauncher.launch(PhotoLibrary.requiredPermissions()) }, filled = false)
                }
            } else {
                if (PhotoLibrary.isPartialAccess(context)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MonoLabel("SELECTED PHOTOS ONLY", color = Pal.TextDim)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "CHANGE",
                            style = MaterialTheme.typography.labelSmall,
                            color = Pal.Accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100))
                                .clickable { permissionLauncher.launch(PhotoLibrary.requiredPermissions()) }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
                if (batchProgress != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(100))
                            .background(Pal.AccentSoft)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(batchProgress, Modifier.weight(1f), color = Pal.Accent, style = MaterialTheme.typography.bodySmall)
                        if (retryBatch != null) androidx.compose.material3.TextButton(retryBatch) { Text("Retry failed") }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                Box(Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(108.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = if (selecting) 96.dp else 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        items(images, key = { it.id }) { image ->
                            LibraryTile(
                                image = image,
                                selecting = selecting,
                                selected = image.uri in selected,
                                onClick = {
                                    if (selecting) {
                                        if (image.uri in selected) selected.remove(image.uri) else selected.add(image.uri)
                                    } else onPick(image.uri)
                                }
                            )
                        }
                    }
                    if (selecting) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(Pal.Surface.copy(alpha = 0.96f))
                                .border(1.dp, Pal.Line)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MonoLabel("${selected.size} SELECTED", color = Pal.TextDim, modifier = Modifier.weight(1f))
                            AnatejButton(
                                text = if (selected.isEmpty()) "Select photos" else "Choose edits",
                                onClick = {
                                    showGroups = true
                                },
                                enabled = selected.isNotEmpty()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryTile(
    image: LibraryImage,
    selecting: Boolean = false,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember(image.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(image.uri) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(image.uri, Size(420, 420), null) }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(Pal.Surface2)
            .clickable { onClick() }
    ) {
        val preview = bitmap
        if (preview != null) {
            Image(
                bitmap = preview.asImageBitmap(),
                contentDescription = image.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text("…", color = Pal.TextDim, modifier = Modifier.align(Alignment.Center))
        }
        if (selecting) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (selected) Pal.Accent else Color.Black.copy(alpha = 0.45f))
                    .border(1.5.dp, if (selected) Pal.Accent else Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) Text("✓", color = Pal.AccentInk, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (image.width > 0 && image.height > 0) {
            Text(
                text = "${image.width}×${image.height}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 7.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}
