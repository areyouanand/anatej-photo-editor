package com.anatej.photo.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anatej.photo.ui.components.AnatejBackdrop
import com.anatej.photo.ui.components.AnatejButton
import com.anatej.photo.ui.components.ApertureMark
import com.anatej.photo.ui.components.MonoLabel
import com.anatej.photo.ui.theme.Pal

@Composable
fun HomeScreen(
    hasSession: Boolean,
    sessionName: String,
    onOpenPhoto: () -> Unit,
    onResume: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLibrary: () -> Unit
) {
    AnatejBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(
                        text = "ANATEJ",
                        style = MaterialTheme.typography.labelMedium,
                        color = Pal.Accent,
                        letterSpacing = 5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "PHOTO EDITOR",
                        style = MaterialTheme.typography.labelSmall,
                        color = Pal.TextDim,
                        letterSpacing = 2.2.sp
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = Pal.Text, modifier = Modifier.size(21.dp))
                }
            }

            Spacer(Modifier.height(26.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(Brush.linearGradient(listOf(Pal.Surface2, Pal.Surface)))
                    .border(1.dp, Pal.Line, RoundedCornerShape(26.dp))
                    .padding(22.dp)
            ) {
                ApertureMark(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 58.dp, y = (-52).dp)
                        .size(230.dp),
                    color = Pal.Accent.copy(alpha = 0.55f)
                )
                Column(Modifier.fillMaxWidth(0.78f)) {
                    MonoLabel("OFFLINE DARKROOM", Pal.Accent)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Your pocket\ndarkroom.",
                        style = MaterialTheme.typography.displaySmall,
                        color = Pal.Text
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Portrait relight, film stocks, 3D LUTs and precise crop — all on this phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Pal.TextDim
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            if (hasSession) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Pal.Surface2)
                        .border(1.dp, Pal.Line, RoundedCornerShape(18.dp))
                        .clickable { onResume() }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        MonoLabel("CONTINUE EDITING", Pal.Accent)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = sessionName.ifBlank { "Current photo" },
                            style = MaterialTheme.typography.titleMedium,
                            color = Pal.Text,
                            maxLines = 1
                        )
                    }
                    Text("›", style = MaterialTheme.typography.headlineMedium, color = Pal.Accent)
                }
                Spacer(Modifier.height(10.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AnatejButton(
                    text = "Choose a photo",
                    onClick = onOpenPhoto,
                    modifier = Modifier.weight(1.35f)
                )
                AnatejButton(
                    text = "Library",
                    onClick = onOpenLibrary,
                    modifier = Modifier.weight(1f),
                    filled = false
                )
            }

            Spacer(Modifier.height(26.dp))
            MonoLabel("WHAT'S INSIDE", Pal.TextDim)
            Spacer(Modifier.height(10.dp))

            FeatureCard("01", "Portrait light", "Relight the subject after the shot. One slider for face brightness, advanced tools for direction, softbox or flashlight style.", Pal.Accent)
            Spacer(Modifier.height(8.dp))
            FeatureCard("02", "Film looks & LUTs", "31 film-inspired stocks with grain, bloom and halation, plus 3D .cube LUTs with live previews.", Color(0xFF9DC4FF))
            Spacer(Modifier.height(8.dp))
            FeatureCard("03", "Crop, straighten, square", "Handle-based crop, aspect locks, straighten, rotate and flip — plus Square Pic with blurred bars.", Color(0xFF9FE3B4))

            Spacer(Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Pal.Good))
                Spacer(Modifier.width(8.dp))
                MonoLabel("NO NETWORK · NO ACCOUNT · NO TELEMETRY", Pal.TextDim)
            }
        }
    }
}

@Composable
private fun FeatureCard(tag: String, title: String, body: String, accent: Color) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Pal.Surface)
            .border(1.dp, Pal.Line, shape)
            .padding(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Text(tag, style = MaterialTheme.typography.labelMedium, color = accent)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Pal.Text)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = Pal.TextDim)
        }
    }
}
