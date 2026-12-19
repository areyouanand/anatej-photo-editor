package com.anatej.photo.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anatej.photo.engine.PhotoRenderer
import com.anatej.photo.engine.StudioEffects
import com.anatej.photo.model.*
import com.anatej.photo.ui.theme.Pal
import kotlinx.coroutines.*
import kotlin.math.*

private val tools = listOf("Histogram", "Color wheels", "Brush", "Gradient", "Lens", "Border")

@Composable
fun StudioActions(state: EditorUiState, viewModel: EditorViewModel, onBack: () -> Unit) {
    var discard by remember { mutableStateOf(false) }
    if (discard) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text("Discard this draft?") },
        text = { Text("The current edits will be removed. Your original photo, named versions and exported copies stay on the device.") },
        confirmButton = { TextButton({
            discard = false
            viewModel.discardSession()
            onBack()
        }) { Text("Discard draft", color = Pal.Danger) } },
        dismissButton = { TextButton({ discard = false }) { Text("Cancel") } }
    )
    var menu by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf<String?>(null) }
    Box {
        IconButton({ menu = true }, Modifier.size(44.dp), enabled = state.source != null) {
            Icon(Icons.Default.MoreVert, "History and advanced tools", tint = Pal.Text)
        }
        DropdownMenu(menu, { menu = false }) {
            ProjectActions(state, viewModel)
            HorizontalDivider()
            tools.forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = { menu = false; tool = name })
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Discard draft", color = Pal.Danger) },
                enabled = !state.saving && !state.sharing && state.batchProgress == null,
                onClick = { menu = false; discard = true })
        }
    }
    tool?.let { name ->
        Dialog({ tool = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(color = Pal.Bg, contentColor = Pal.Text) { StudioPanel(state, name, { tool = null }) {
                if (it != state.studio) viewModel.setStudio(it)
                tool = null
            } }
        }
    }
}

private data class Proof(val bitmap: Bitmap, val bins: Array<IntArray>, val low: Int, val high: Int)

private fun proof(state: EditorUiState, recipe: StudioRecipe, clipping: Boolean, frame: Boolean): Proof {
    val rendered = PhotoRenderer.render(requireNotNull(state.source), state.adjustments, state.look,
        state.lookStrength, state.light, 600, state.lut, state.lutStrength, state.subjectMask,
        state.relightNormals, curve = state.curve, hsl = state.hsl, studio = recipe)
    val bmp = if (frame) StudioEffects.frame(rendered, recipe) else rendered
    if (bmp !== rendered) rendered.recycle()
    val bins = Array(4) { IntArray(256) }
    var low = 0
    var high = 0
    val pixels = IntArray(bmp.width*bmp.height)
    bmp.getPixels(pixels,0,bmp.width,0,0,bmp.width,bmp.height)
    for (i in pixels.indices) {
        val rgb = pixels[i]
        val r = rgb ushr 16 and 255
        val g = rgb ushr 8 and 255
        val b = rgb and 255
        bins[0][r]++; bins[1][g]++; bins[2][b]++
        val lum = (54*r+183*g+19*b) shr 8
        bins[3][lum]++
        if (lum <= 1) { low++; if (clipping) pixels[i] = 0xff386bff.toInt() }
        if (lum >= 254) { high++; if (clipping) pixels[i] = 0xffff4545.toInt() }
    }
    if (clipping) bmp.setPixels(pixels,0,bmp.width,0,0,bmp.width,bmp.height)
    return Proof(bmp,bins,low,high)
}

@Composable
private fun StudioPanel(state: EditorUiState, name: String, close: () -> Unit, apply: (StudioRecipe) -> Unit) {
    val source = state.source ?: return
    var recipe by remember { mutableStateOf(state.studio) }
    var radius by remember { mutableFloatStateOf(.08f) }
    var clipping by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Proof?>(null) }
    var band by remember { mutableIntStateOf(1) }
    var paint by remember { mutableStateOf(false) }
    val latestRadius by rememberUpdatedState(radius)
    LaunchedEffect(recipe, clipping, paint) {
        if (paint) return@LaunchedEffect
        val value = recipe
        val warn = clipping
        delay(70)
        preview = withContext(Dispatchers.Default) { proof(state,value,warn,name == "Border") }
    }
    Column(Modifier.fillMaxSize().background(Pal.Bg).safeDrawingPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(close) { Text("Cancel") }
            Spacer(Modifier.weight(1f))
            Text(name, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            TextButton({ apply(recipe) }) { Text(if (name == "Histogram") "Done" else "Apply") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val ratio = source.width.toFloat()/source.height
            val width = minOf(maxWidth, maxHeight*ratio)
            val brush = name == "Brush"
            val gestures = if (!brush) Modifier else Modifier.pointerInput(Unit) {
                fun add(pos: Offset) {
                    val d = Dab((pos.x/size.width).coerceIn(0f,1f), (pos.y/size.height).coerceIn(0f,1f), latestRadius)
                    recipe = recipe.copy(dabs = recipe.dabs + d, brush = recipe.brush.takeUnless { it == 0f } ?: .5f)
                }
                detectDragGestures(onDragStart = { paint = true; add(it) }, onDragEnd = { paint = false },
                    onDragCancel = { paint = false }) { change, _ -> change.consume(); add(change.position) }
            }.pointerInput(Unit) {
                detectTapGestures { p ->
                    recipe = recipe.copy(dabs = recipe.dabs + Dab(p.x/size.width,p.y/size.height,latestRadius),
                        brush = recipe.brush.takeUnless { it == 0f } ?: .5f)
                }
            }
            Box(Modifier.size(width,width/ratio).then(gestures)) {
                Image((preview?.bitmap ?: source).asImageBitmap(), "Full image preview", Modifier.fillMaxSize())
                if (paint) Canvas(Modifier.fillMaxSize()) {
                    recipe.dabs.forEach {
                        drawCircle(Pal.Accent.copy(alpha=.32f),it.radius*size.minDimension,Offset(it.x*size.width,it.y*size.height))
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().fillMaxHeight(.40f).verticalScroll(rememberScrollState()).padding(vertical=8.dp)) {
            when (name) {
                "Histogram" -> preview?.let { data ->
                    val n = data.bitmap.width*data.bitmap.height
                    val colors = listOf(Color.Red,Color.Green,Color.Cyan,Color.White)
                    Text("RGB and luminance  ·  Before framing")
                    Canvas(Modifier.fillMaxWidth().height(100.dp).padding(vertical=8.dp).background(Pal.Surface2)) {
                        data.bins.forEachIndexed { i, values ->
                            val peak = values.maxOrNull()!!.coerceAtLeast(1)
                            val path = Path()
                            values.forEachIndexed { j,v ->
                                val y = size.height*(1-sqrt(v.toFloat()/peak))
                                if (j == 0) path.moveTo(0f,y) else path.lineTo(size.width*j/255,y)
                            }
                            drawPath(path, colors[i].copy(alpha=.8f), style=Stroke(1.dp.toPx()))
                        }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("Show clipping", Modifier.weight(1f))
                        Switch(clipping, { clipping = it })
                    }
                    Text("Blue shadows %.2f%%   •   Red highlights %.2f%%".format(100f*data.low/n,100f*data.high/n))
                }
                "Color wheels" -> {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("Shadows","Midtones","Highlights").forEachIndexed { i,label ->
                            FilterChip(band == i,{ band = i },{ Text(label) }, Modifier.padding(end=6.dp))
                        }
                    }
                    val wheel = listOf(recipe.shadows,recipe.mids,recipe.highlights)[band]
                    fun change(w: Wheel) {
                        recipe = when (band) {
                            0 -> recipe.copy(shadows=w)
                            1 -> recipe.copy(mids=w)
                            else -> recipe.copy(highlights=w)
                        }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Canvas(Modifier.size(148.dp).semantics { contentDescription = "Choose tint and strength" }
                            .pointerInput(band) {
                                fun select(p: Offset) {
                                    val x = 2*p.x/size.width - 1
                                    val y = 2*p.y/size.height - 1
                                    val len = max(1f,hypot(x,y))
                                    change(Wheel(x/len,y/len))
                                }
                                detectDragGestures(onDragStart = ::select) { c,_ -> c.consume(); select(c.position) }
                            }.pointerInput(band) {
                                detectTapGestures { p ->
                                    val x = 2*p.x/size.width - 1
                                    val y = 2*p.y/size.height - 1
                                    val length = max(1f,hypot(x,y))
                                    change(Wheel(x/length,y/length))
                                }
                            }) {
                            drawCircle(Brush.sweepGradient(listOf(Color.Red,Color.Magenta,Color.Blue,Color.Cyan,Color.Green,Color.Yellow,Color.Red)))
                            drawCircle(Brush.radialGradient(listOf(Color.LightGray,Color.Transparent),radius=size.minDimension/2))
                            val point = center + Offset(wheel.x*center.x,wheel.y*center.y)
                            drawCircle(Color.Black,9.dp.toPx(),point,style=Stroke(3.dp.toPx()))
                            drawCircle(Color.White,9.dp.toPx(),point,style=Stroke(1.5.dp.toPx()))
                        }
                        Column(Modifier.padding(start=16.dp)) {
                            Text("Drag from the center to add a tint.",style=MaterialTheme.typography.bodySmall)
                            TextButton({ change(Wheel()) }) { Text("Reset tint") }
                        }
                    }
                }
                "Brush" -> {
                    Text("Paint on the photo to adjust local exposure.")
                    StudioSlider("Brush radius",radius,.01f.. .3f) { radius = it }
                    StudioSlider("Exposure · EV",recipe.brush,-2f..2f) { recipe = recipe.copy(brush=it) }
                    TextButton({ recipe = recipe.copy(dabs=emptyList(),brush=0f) }) { Text("Clear mask") }
                }
                "Gradient" -> {
                    StudioSlider("Exposure · EV",recipe.gradient,-2f..2f) { recipe=recipe.copy(gradient=it) }
                    StudioSlider("Angle · °",recipe.angle,-180f..180f) { recipe=recipe.copy(angle=it) }
                    StudioSlider("Position",recipe.center,0f..1f) { recipe=recipe.copy(center=it) }
                    TextButton({ recipe=recipe.copy(angle=0f,center=.5f,gradient=0f) }) { Text("Reset gradient") }
                }
                "Lens" -> {
                    Text("Straighten bowed lines with radial correction.")
                    StudioSlider("Barrel / pincushion",recipe.distortion,-.25f.. .25f) { recipe=recipe.copy(distortion=it) }
                    TextButton({ recipe=recipe.copy(distortion=0f) }) { Text("Reset lens") }
                }
                "Border" -> {
                    StudioSlider("Inset width · %",recipe.border*100,0f..12f) { recipe=recipe.copy(border=it/100) }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("Ivory" to 0xfffaf6eb, "White" to 0xffffffff, "Black" to 0xff111111, "Amber" to 0xffefa352).forEach { (label,c) ->
                            FilterChip(recipe.paper==c.toInt(),{ recipe=recipe.copy(paper=c.toInt()) },{ Text(label) },Modifier.padding(end=6.dp))
                        }
                    }
                    Text("The border follows the final crop or square.",style=MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun StudioSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, update: (Float) -> Unit) {
    com.anatej.photo.ui.components.ValueSlider(
        label = label,
        value = value,
        range = range,
        onChange = update,
        format = { "%.2f".format(it) },
        modifier = Modifier.semantics { contentDescription = label }
    )
}
