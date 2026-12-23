package com.qcomtoolbox.calques.editor

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.qcomtoolbox.calques.model.Adjust
import com.qcomtoolbox.calques.model.Align
import com.qcomtoolbox.calques.model.Blend
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.model.Shadow
import com.qcomtoolbox.calques.model.ShapeKind
import com.qcomtoolbox.calques.ui.ColorRow
import com.qcomtoolbox.calques.ui.Gap
import com.qcomtoolbox.calques.ui.LabeledSlider
import com.qcomtoolbox.calques.ui.Pill
import com.qcomtoolbox.calques.ui.ScrollingRow
import com.qcomtoolbox.calques.ui.SectionLabel
import com.qcomtoolbox.calques.ui.ToolButton
import kotlin.math.roundToInt

@Composable
fun PanelHeader(title: String, onDone: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        actions()
        FilledIconButton(onDone) { Icon(Icons.Rounded.Check, "Terminé") }
    }
}

@Composable
private fun PanelBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
fun PanelHost(state: EditorState, panel: Panel) {
    val layer = state.selected
    val close = {
        state.endLive()
        state.panel = null
    }
    Column {
        when {
            panel == Panel.CANVAS -> {
                PanelHeader("Toile", close)
                CanvasPanel(state)
            }
            layer == null -> Unit
            panel == Panel.TEXT -> (layer.content as? Content.Text)?.let { TextPanel(state, layer, it, close) }
            panel == Panel.SHAPE -> (layer.content as? Content.Shape)?.let { ShapePanel(state, layer, it, close) }
            panel == Panel.VECTOR -> (layer.content as? Content.Vector)?.let { vector ->
                PanelHeader("Image vectorielle", close)
                PanelBody {
                    SectionLabel("Couleur unie")
                    fun set(c: Int?) = state.editLayer(layer.id) { it.copy(content = vector.copy(tint = c)) }
                    ColorRow(vector.tint, ::set, allowNone = true, onEyedropper = { state.picker = ::set })
                    SectionLabel("Reste nette à toutes les tailles, même agrandie.")
                }
            }
            panel == Panel.COLOR -> ColorPanel(state, layer, close)
            panel == Panel.SHADOW -> ShadowPanel(state, layer, close)
            panel == Panel.BLEND -> BlendPanel(state, layer, close)
            panel == Panel.ARRANGE -> ArrangePanel(state, layer, close)
        }
    }
}

@Composable
private fun TextPanel(state: EditorState, layer: Layer, text: Content.Text, close: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    fun set(block: (Content.Text) -> Content.Text) = state.editLayer(layer.id) { l -> l.copy(content = block(l.content as Content.Text)) }
    fun live(block: (Content.Text) -> Content.Text) = state.liveLayer(layer.id) { l -> l.copy(content = block(l.content as Content.Text)) }

    var fonts by remember { mutableStateOf(state.renderer.fonts.fonts) }
    val importFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) state.run {
            val font = state.background { state.renderer.fonts.import(uri, displayName(context, uri)) }
            state.renderer.fontsChanged()
            fonts = state.renderer.fonts.fonts
            set { it.copy(font = font.key) }
        }
    }

    PanelHeader("Texte", close) {
        TextButton({ state.editingText = layer.id }) {
            Icon(Icons.Rounded.Edit, null, Modifier.padding(end = 6.dp))
            Text("Modifier")
        }
    }
    ScrollingRow(spacing = 8.dp) {
        listOf("Police", "Style", "Couleur", "Contour", "Fond").forEachIndexed { i, label -> Pill(label, tab == i) { tab = i } }
    }
    PanelBody {
        when (tab) {
            0 -> ScrollingRow(spacing = 8.dp) {
                Pill("Importer", false, icon = Icons.Rounded.Add) { importFont.launch(arrayOf("font/*", "application/x-font-ttf", "application/octet-stream")) }
                for (f in fonts) {
                    val selected = f.key == text.font
                    TextButton({ set { it.copy(font = f.key) } }) {
                        Text(
                            f.label,
                            fontFamily = remember(f.key) { FontFamily(f.typeface) },
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = null),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            1 -> {
                ScrollingRow(spacing = 8.dp) {
                    Pill("Gras", text.bold, icon = Icons.Rounded.FormatBold) { set { it.copy(bold = !it.bold) } }
                    Pill("Italique", text.italic, icon = Icons.Rounded.FormatItalic) { set { it.copy(italic = !it.italic) } }
                    Pill("Gauche", text.align == Align.LEFT, icon = Icons.AutoMirrored.Rounded.FormatAlignLeft) { set { it.copy(align = Align.LEFT) } }
                    Pill("Centre", text.align == Align.CENTER, icon = Icons.Rounded.FormatAlignCenter) { set { it.copy(align = Align.CENTER) } }
                    Pill("Droite", text.align == Align.RIGHT, icon = Icons.AutoMirrored.Rounded.FormatAlignRight) { set { it.copy(align = Align.RIGHT) } }
                }
                LabeledSlider("Lettres", text.letterSpacing, { v -> live { it.copy(letterSpacing = v) } }, range = -0.1f..0.6f, reset = 0f, onFinished = state::endLive)
                LabeledSlider("Lignes", text.lineSpacing, { v -> live { it.copy(lineSpacing = v) } }, range = 0.6f..2f, reset = 1f, onFinished = state::endLive)
            }
            2 -> {
                val pick = { c: Int? -> if (c != null) set { it.copy(color = c) } }
                ColorRow(text.color, pick, onEyedropper = { state.picker = pick })
            }
            3 -> {
                LabeledSlider("Épaisseur", text.outline, { v -> live { it.copy(outline = v) } }, range = 0f..0.4f, reset = 0f, display = { "${(it * 250).roundToInt()}" }, onFinished = state::endLive)
                val pick = { c: Int? -> if (c != null) set { it.copy(outlineColor = c, outline = if (it.outline == 0f) 0.12f else it.outline) } }
                ColorRow(text.outlineColor, pick, onEyedropper = { state.picker = pick })
            }
            4 -> {
                val pick = { c: Int? -> set { it.copy(background = c) } }
                ColorRow(text.background, pick, allowNone = true, onEyedropper = { state.picker = pick })
            }
        }
    }
}

val ShapeKind.label
    get() = when (this) {
        ShapeKind.RECTANGLE -> "Rectangle"
        ShapeKind.ELLIPSE -> "Ellipse"
        ShapeKind.TRIANGLE -> "Triangle"
        ShapeKind.STAR -> "Étoile"
        ShapeKind.HEART -> "Cœur"
        ShapeKind.HEXAGON -> "Hexagone"
        ShapeKind.BUBBLE -> "Bulle"
        ShapeKind.ARROW -> "Flèche"
        ShapeKind.LINE -> "Ligne"
    }

@Composable
private fun ShapePanel(state: EditorState, layer: Layer, shape: Content.Shape, close: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    fun set(block: (Content.Shape) -> Content.Shape) = state.editLayer(layer.id) { l -> l.copy(content = block(l.content as Content.Shape)) }
    fun live(block: (Content.Shape) -> Content.Shape) = state.liveLayer(layer.id) { l -> l.copy(content = block(l.content as Content.Shape)) }
    PanelHeader("Forme", close)
    ScrollingRow(spacing = 8.dp) {
        listOf("Type", "Remplissage", "Contour").forEachIndexed { i, label -> Pill(label, tab == i) { tab = i } }
    }
    PanelBody {
        when (tab) {
            0 -> {
                ScrollingRow(spacing = 8.dp) {
                    ShapeKind.entries.forEach { k -> Pill(k.label, shape.kind == k) { set { it.copy(kind = k) } } }
                }
                LabeledSlider("Arrondi", shape.corner, { v -> live { it.copy(corner = v) } }, reset = 0f, onFinished = state::endLive)
            }
            1 -> {
                val pick = { c: Int? -> set { it.copy(fill = c, stroke = if (c == null) it.stroke ?: it.fill else it.stroke) } }
                ColorRow(shape.fill, pick, allowNone = true, onEyedropper = { state.picker = pick })
            }
            2 -> {
                val most = minOf(shape.width, shape.height) / 2
                LabeledSlider("Épaisseur", shape.strokeWidth / most, { v -> live { it.copy(strokeWidth = v * most) } }, range = 0.01f..1f, onFinished = state::endLive)
                val pick = { c: Int? -> set { it.copy(stroke = c, fill = if (c == null) it.fill ?: it.stroke else it.fill) } }
                ColorRow(shape.stroke, pick, allowNone = true, onEyedropper = { state.picker = pick })
            }
        }
    }
}

@Composable
private fun ColorPanel(state: EditorState, layer: Layer, close: () -> Unit) {
    val a = layer.adjust
    fun live(block: (Adjust) -> Adjust) = state.liveLayer(layer.id) { it.copy(adjust = block(it.adjust)) }
    PanelHeader("Couleurs", close) {
        TextButton({ state.editLayer(layer.id) { it.copy(adjust = Adjust()) } }, enabled = !a.isIdentity) { Text("Réinitialiser") }
    }
    PanelBody {
        val range = -1f..1f
        LabeledSlider("Luminosité", a.brightness, { v -> live { it.copy(brightness = v) } }, range = range, reset = 0f, onFinished = state::endLive)
        LabeledSlider("Contraste", a.contrast, { v -> live { it.copy(contrast = v) } }, range = range, reset = 0f, onFinished = state::endLive)
        LabeledSlider("Saturation", a.saturation, { v -> live { it.copy(saturation = v) } }, range = range, reset = 0f, onFinished = state::endLive)
        LabeledSlider("Chaleur", a.temperature, { v -> live { it.copy(temperature = v) } }, range = range, reset = 0f, onFinished = state::endLive)
        LabeledSlider("Teinte", a.hue, { v -> live { it.copy(hue = v) } }, range = range, reset = 0f, display = { "${(it * 180).roundToInt()}°" }, onFinished = state::endLive)
    }
}

@Composable
private fun ShadowPanel(state: EditorState, layer: Layer, close: () -> Unit) {
    val s = layer.shadow
    fun live(block: (Shadow) -> Shadow) = state.liveLayer(layer.id) { it.copy(shadow = block(it.shadow ?: Shadow())) }
    PanelHeader("Ombre", close) {
        if (s == null) {
            TextButton({ state.editLayer(layer.id) { it.copy(shadow = Shadow()) } }) { Text("Activer") }
        } else {
            TextButton({ state.editLayer(layer.id) { it.copy(shadow = null) } }) { Text("Retirer") }
        }
    }
    PanelBody {
        if (s == null) {
            SectionLabel("Détache le calque de ce qui se trouve derrière lui.")
            Gap(8.dp)
            return@PanelBody
        }
        LabeledSlider("Opacité", s.opacity, { v -> live { it.copy(opacity = v) } }, onFinished = state::endLive)
        LabeledSlider("Flou", s.blur, { v -> live { it.copy(blur = v) } }, range = 0f..0.15f, display = { "${(it / 0.15f * 100).roundToInt()}" }, onFinished = state::endLive)
        LabeledSlider("Distance", s.distance, { v -> live { it.copy(distance = v) } }, range = 0f..0.3f, display = { "${(it / 0.3f * 100).roundToInt()}" }, onFinished = state::endLive)
        LabeledSlider("Angle", s.angle, { v -> live { it.copy(angle = v) } }, range = 0f..360f, display = { "${it.roundToInt()}°" }, onFinished = state::endLive)
        val pick = { c: Int? -> if (c != null) state.editLayer(layer.id) { it.copy(shadow = it.shadow?.copy(color = c)) } }
        ColorRow(s.color, pick, onEyedropper = { state.picker = pick })
    }
}

val Blend.label
    get() = when (this) {
        Blend.NORMAL -> "Normal"
        Blend.MULTIPLY -> "Produit"
        Blend.SCREEN -> "Superposition"
        Blend.OVERLAY -> "Incrustation"
        Blend.DARKEN -> "Obscurcir"
        Blend.LIGHTEN -> "Éclaircir"
        Blend.COLOR_DODGE -> "Densité couleur –"
        Blend.COLOR_BURN -> "Densité couleur +"
        Blend.HARD_LIGHT -> "Lumière crue"
        Blend.SOFT_LIGHT -> "Lumière tamisée"
        Blend.DIFFERENCE -> "Différence"
        Blend.EXCLUSION -> "Exclusion"
        Blend.ADD -> "Addition"
        Blend.HUE -> "Teinte"
        Blend.SATURATION -> "Saturation"
        Blend.COLOR -> "Couleur"
        Blend.LUMINOSITY -> "Luminosité"
    }

@Composable
private fun BlendPanel(state: EditorState, layer: Layer, close: () -> Unit) {
    PanelHeader("Opacité et fusion", close)
    PanelBody {
        LabeledSlider("Opacité", layer.opacity, { v -> state.liveLayer(layer.id) { it.copy(opacity = v) } }, reset = 1f, onFinished = state::endLive)
        ScrollingRow(spacing = 8.dp) {
            Blend.entries.forEach { b -> Pill(b.label, layer.blend == b) { state.editLayer(layer.id) { it.copy(blend = b) } } }
        }
    }
}

@Composable
private fun ArrangePanel(state: EditorState, layer: Layer, close: () -> Unit) {
    PanelHeader("Placement", close)
    PanelBody {
        ScrollingRow {
            ToolButton(Icons.Rounded.FitScreen, "Adapter") { state.fit(layer.id, Fit.CONTAIN) }
            ToolButton(Icons.Rounded.ZoomOutMap, "Remplir") { state.fit(layer.id, Fit.COVER) }
            ToolButton(Icons.Rounded.CenterFocusStrong, "Centrer") { state.fit(layer.id, Fit.CENTER) }
            ToolButton(Icons.Rounded.Flip, "Miroir H") {
                state.editLayer(layer.id) { it.copy(transform = it.transform.copy(flipH = !it.transform.flipH)) }
            }
            ToolButton(Icons.Rounded.Flip, "Miroir V", iconModifier = Modifier.rotate(90f)) {
                state.editLayer(layer.id) { it.copy(transform = it.transform.copy(flipV = !it.transform.flipV)) }
            }
            ToolButton(Icons.Rounded.RestartAlt, "Redresser") { state.fit(layer.id, Fit.RESET) }
        }
        LabeledSlider(
            "Rotation",
            ((layer.transform.rotation + 540) % 360) - 180,
            { v -> state.liveLayer(layer.id) { it.copy(transform = it.transform.copy(rotation = v)) } },
            range = -180f..180f,
            reset = 0f,
            display = { "${it.roundToInt()}°" },
            onFinished = state::endLive,
        )
    }
}

@Composable
private fun CanvasPanel(state: EditorState) {
    var resizing by remember { mutableStateOf(false) }
    PanelBody {
        ScrollingRow {
            ToolButton(Icons.Rounded.Crop, "Recadrer") { state.startCrop(null) }
            ToolButton(Icons.Rounded.AspectRatio, "Dimensions") { resizing = true }
        }
        SectionLabel("Couleur de fond")
        val pick = { c: Int? -> state.edit { it.copy(background = c) } }
        ColorRow(state.doc.background, pick, allowNone = true, onEyedropper = { state.picker = pick })
    }
    if (resizing) {
        SizeDialog("Dimensions de la toile", state.doc.width, state.doc.height, "Appliquer", { resizing = false }) { w, h, scale ->
            resizing = false
            state.resize(w, h, scale)
        }
    }
}

const val MAX_CANVAS_SIDE = 8192

/** Saisie d'une taille en pixels. Pour un nouveau projet, [offerScale] masque l'option de mise à l'échelle. */
@Composable
fun SizeDialog(
    title: String,
    width: Int,
    height: Int,
    confirm: String,
    onDismiss: () -> Unit,
    offerScale: Boolean = true,
    onConfirm: (Int, Int, Boolean) -> Unit,
) {
    var w by remember { mutableStateOf(width.toString()) }
    var h by remember { mutableStateOf(height.toString()) }
    var scale by remember { mutableStateOf(offerScale) }
    val valid = (w.toIntOrNull() ?: 0) in 1..MAX_CANVAS_SIDE && (h.toIntOrNull() ?: 0) in 1..MAX_CANVAS_SIDE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val number = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number)
                    OutlinedTextField(w, { w = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f), label = { Text("Largeur") }, singleLine = true, keyboardOptions = number)
                    OutlinedTextField(h, { h = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f), label = { Text("Hauteur") }, singleLine = true, keyboardOptions = number)
                }
                if (!valid) Text("Entre 1 et $MAX_CANVAS_SIDE pixels", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (offerScale) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(scale, { scale = it })
                    Text("Agrandir ou réduire aussi le contenu")
                }
            }
        },
        confirmButton = { TextButton({ onConfirm(w.toInt(), h.toInt(), scale) }, enabled = valid) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Annuler") } },
    )
}

fun displayName(context: android.content.Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
}.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Fichier"
