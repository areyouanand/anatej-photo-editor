package com.anatej.photo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anatej.photo.ui.theme.Pal

/** Bottom-sheet source chooser with three clear routes. */
@Composable
fun SourceSheet(
    onDismiss: () -> Unit,
    onLibrary: () -> Unit,
    onFiles: () -> Unit,
    onPhotoPicker: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Pal.Scrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(Pal.Surface)
                .border(1.dp, Pal.Line, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(horizontal = 18.dp)
                .padding(top = 12.dp, bottom = 26.dp)
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(RoundedCornerShape(100))
                    .background(Pal.Surface3)
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Open a photo",
                style = MaterialTheme.typography.titleLarge,
                color = Pal.Text
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Everything stays on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = Pal.TextDim
            )
            Spacer(Modifier.height(16.dp))
            SourceRow(
                badge = "1",
                title = "Photo library",
                subtitle = "Browse your on-device gallery",
                onClick = onLibrary
            )
            Spacer(Modifier.height(8.dp))
            SourceRow(
                badge = "2",
                title = "System photo picker",
                subtitle = "Choose a photo without granting access",
                onClick = onPhotoPicker
            )
            Spacer(Modifier.height(8.dp))
            SourceRow(
                badge = "3",
                title = "Files",
                subtitle = "Pick any image from storage",
                onClick = onFiles
            )
        }
    }
}

@Composable
private fun SourceRow(
    badge: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Pal.Surface2)
            .border(1.dp, Pal.Line, shape)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Pal.AccentSoft),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                color = Pal.Accent
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Pal.Text
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Pal.TextDim
            )
        }
        Text(
            text = "›",
            style = MaterialTheme.typography.titleLarge,
            color = Pal.TextDim
        )
    }
}
