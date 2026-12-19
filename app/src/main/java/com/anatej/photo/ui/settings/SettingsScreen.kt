package com.anatej.photo.ui.settings

import androidx.core.net.toUri
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.anatej.photo.BuildConfig
import com.anatej.photo.ui.components.AnatejBackdrop
import com.anatej.photo.ui.components.AnatejSwitch
import com.anatej.photo.ui.components.MonoLabel
import com.anatej.photo.ui.components.PillChip
import com.anatej.photo.ui.components.ValueSlider
import com.anatej.photo.ui.theme.Pal
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    scanOnImport: Boolean,
    onScanOnImportChange: (Boolean) -> Unit,
    subjectMasking: Boolean,
    onSubjectMaskingChange: (Boolean) -> Unit,
    exportQuality: Int,
    onExportQualityChange: (Int) -> Unit,
    preserveExif: Boolean = true,
    onPreserveExifChange: (Boolean) -> Unit = {},
    exportFormat: String = "JPEG",
    onExportFormatChange: (String) -> Unit = {},
    exportMaxDim: Int = 3000,
    onExportMaxDimChange: (Int) -> Unit = {},
    watermarkEnabled: Boolean = false,
    onWatermarkEnabledChange: (Boolean) -> Unit = {},
    watermarkText: String = "",
    onWatermarkTextChange: (String) -> Unit = {},
    onBack: () -> Unit,
    onRestoreDefaults: () -> Unit
) {
    val context = LocalContext.current
    AnatejBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Pal.Text)
                }
                Spacer(Modifier.size(4.dp))
                Column {
                    Text("Settings", style = MaterialTheme.typography.titleLarge, color = Pal.Text)
                    MonoLabel("VERSION ${BuildConfig.VERSION_NAME} · BUILD ${BuildConfig.VERSION_CODE}", color = Pal.TextDim)
                }
            }

            Spacer(Modifier.height(18.dp))
            Section("Import")
            SettingCard {
                SettingRow(
                    title = "Scan on import",
                    subtitle = "Measure exposure and find the subject when a photo opens",
                    checked = scanOnImport,
                    onChange = onScanOnImportChange
                )
                Divider()
                SettingRow(
                    title = "Subject masking",
                    subtitle = "Keep portrait light on the detected person",
                    checked = subjectMasking,
                    onChange = onSubjectMaskingChange
                )
            }

            Spacer(Modifier.height(14.dp))
            Section("Export defaults")
            SettingCard {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    ValueSlider(
                        label = "JPEG quality",
                        value = exportQuality.toFloat(),
                        range = 70f..100f,
                        onChange = { onExportQualityChange(it.roundToInt()) },
                        format = { "${it.roundToInt()}%" },
                        defaultValue = 95f
                    )
                }
                Divider()
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text("Output format", style = MaterialTheme.typography.titleMedium, color = Pal.Text)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillChip("JPEG", exportFormat == "JPEG", onClick = { onExportFormatChange("JPEG") })
                        PillChip("PNG", exportFormat == "PNG", onClick = { onExportFormatChange("PNG") })
                        PillChip(
                            "Ultra HDR",
                            exportFormat == "UltraHDR",
                            onClick = { onExportFormatChange("UltraHDR") },
                            enabled = Build.VERSION.SDK_INT >= 34
                        )
                    }
                    if (Build.VERSION.SDK_INT < 34) {
                        MonoLabel("ULTRA HDR REQUIRES ANDROID 14+", color = Pal.TextDim)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Longest edge", style = MaterialTheme.typography.titleMedium, color = Pal.Text)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PillChip("Original", exportMaxDim == 0, onClick = { onExportMaxDimChange(0) })
                        PillChip("1080", exportMaxDim == 1080, onClick = { onExportMaxDimChange(1080) })
                        PillChip("1600", exportMaxDim == 1600, onClick = { onExportMaxDimChange(1600) })
                        PillChip("2048", exportMaxDim == 2048, onClick = { onExportMaxDimChange(2048) })
                        PillChip("3000", exportMaxDim == 3000, onClick = { onExportMaxDimChange(3000) })
                    }
                }
                Divider()
                SettingRow(
                    title = "Watermark",
                    subtitle = "Stamp text on the bottom-right corner of exports",
                    checked = watermarkEnabled,
                    onChange = onWatermarkEnabledChange
                )
                if (watermarkEnabled) {
                    OutlinedTextField(
                        value = watermarkText,
                        onValueChange = onWatermarkTextChange,
                        label = { Text("Watermark text") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }
                Divider()
                SettingRow(
                    title = "Preserve camera EXIF",
                    subtitle = "Copy safe metadata to exports. GPS is never read.",
                    checked = preserveExif,
                    onChange = onPreserveExifChange
                )
            }

            Spacer(Modifier.height(14.dp))
            Section("About")
            SettingCard {
                Column(Modifier.padding(14.dp)) {
                    Text("Anatej Photo Editor", style = MaterialTheme.typography.titleMedium, color = Pal.Text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Offline portrait and film studio. Analysis, segmentation, depth relighting, LUTs and export all run on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Pal.TextDim
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillChip("GitHub", false, onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, "https://github.com/areyouanand/anatej-photo-editor".toUri())
                                )
                            }
                        })
                        PillChip("Restore defaults", false, onClick = onRestoreDefaults)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = Pal.Accent,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Pal.Surface)

    ) { content() }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Pal.Text)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Pal.TextDim)
        }
        AnatejSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Pal.Line))
}
