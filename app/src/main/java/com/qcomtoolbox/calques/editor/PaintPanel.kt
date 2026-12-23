package com.qcomtoolbox.calques.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop169
import androidx.compose.material.icons.rounded.FormatColorFill
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.HighlightAlt
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Flare
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.qcomtoolbox.calques.ui.ColorRow
import com.qcomtoolbox.calques.ui.EraserIcon
import com.qcomtoolbox.calques.ui.LabeledSlider
import com.qcomtoolbox.calques.ui.Pill
import com.qcomtoolbox.calques.ui.ScrollingRow
import com.qcomtoolbox.calques.ui.SectionLabel
import com.qcomtoolbox.calques.ui.ToolButton
import kotlin.math.sqrt

private data class Tool(val action: PaintAction, val label: String, val icon: ImageVector)

private val DRAW_TOOLS = listOf(
    Tool(PaintAction.PEN, "Pinceau", Icons.Rounded.Brush),
    Tool(PaintAction.MARKER, "Surligneur", Icons.Rounded.BorderColor),
    Tool(PaintAction.NEON, "Néon", Icons.Rounded.Flare),
    Tool(PaintAction.ERASER, "Gomme", EraserIcon),
    Tool(PaintAction.BUCKET, "Remplir", Icons.Rounded.FormatColorFill),
    Tool(PaintAction.LINE, "Ligne", Icons.Rounded.HorizontalRule),
    Tool(PaintAction.ARROW, "Flèche", Icons.AutoMirrored.Rounded.ArrowForward),
    Tool(PaintAction.RECTANGLE, "Rectangle", Icons.Rounded.Crop169),
    Tool(PaintAction.ELLIPSE, "Ellipse", Icons.Rounded.RadioButtonUnchecked),
)

private val CUT_TOOLS = listOf(
    Tool(PaintAction.ERASER, "Gomme", EraserIcon),
    Tool(PaintAction.WAND, "Baguette", Icons.Rounded.AutoFixHigh),
    Tool(PaintAction.LASSO_KEEP, "Garder", Icons.Rounded.HighlightAlt),
    Tool(PaintAction.LASSO_ERASE, "Enlever", Icons.Rounded.Gesture),
    Tool(PaintAction.RESTORE, "Restaurer", Icons.Rounded.Healing),
)

@Composable
fun PaintPanel(state: EditorState, mode: PaintMode) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(state::cancelPaint) { Icon(Icons.Rounded.Close, "Annuler") }
            Text(if (mode.isCut) "Détourer" else "Dessiner", Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleMedium)
            // La lecture de revision rafraîchit l'état des boutons après chaque trait.
            val revision = mode.revision
            IconButton({ state.paintUndo() }, enabled = revision >= 0 && mode.session.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, "Annuler le dernier trait") }
            IconButton({ state.paintRedo() }, enabled = revision >= 0 && mode.session.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, "Rétablir le trait") }
            FilledIconButton(state::finishPaint) { Icon(Icons.Rounded.Check, "Terminé") }
        }
        val action = mode.action
        when {
            action == PaintAction.WAND -> {
                LabeledSlider("Tolérance", mode.tolerance, { mode.tolerance = it })
                ScrollingRow(spacing = 8.dp) {
                    Pill("Zone touchée", mode.contiguous) { mode.contiguous = true }
                    Pill("Toute l'image", !mode.contiguous) { mode.contiguous = false }
                }
            }
            action == PaintAction.LASSO_KEEP -> SectionLabel("Entourez du doigt ce qu'il faut garder.")
            action == PaintAction.LASSO_ERASE -> SectionLabel("Entourez du doigt ce qu'il faut enlever.")
            action == PaintAction.BUCKET -> LabeledSlider("Tolérance", mode.tolerance, { mode.tolerance = it })
            else -> {
                // Échelle quadratique : plus de précision sur les petites épaisseurs.
                LabeledSlider("Taille", sqrt(mode.size / 0.25f), { mode.size = (it * it * 0.25f).coerceAtLeast(0.0008f) })
                if (action != PaintAction.NEON) LabeledSlider("Douceur", mode.softness, { mode.softness = it })
                if (!mode.isCut) LabeledSlider("Opacité", mode.opacity, { mode.opacity = it })
            }
        }
        if (!mode.isCut && action != PaintAction.ERASER) {
            val pick = { c: Int? -> if (c != null) mode.color = c }
            ColorRow(mode.color, pick, onEyedropper = { state.picker = pick })
        }
        ScrollingRow(Modifier.padding(bottom = 6.dp)) {
            for (t in if (mode.isCut) CUT_TOOLS else DRAW_TOOLS) {
                ToolButton(t.icon, t.label, selected = t.action == action) { mode.action = t.action }
            }
        }
    }
}

private val RATIOS = listOf("Libre" to null, "1:1" to 1f, "4:5" to 4 / 5f, "9:16" to 9 / 16f, "3:4" to 3 / 4f, "4:3" to 4 / 3f, "16:9" to 16 / 9f)

@Composable
fun CropPanel(state: EditorState, mode: CropMode) {
    Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(state::cancelCrop) { Icon(Icons.Rounded.Close, "Annuler") }
            Text(if (mode.layer == null) "Recadrer la toile" else "Rogner le calque", Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleMedium)
            Text(
                "${mode.rect.width().toInt()} × ${mode.rect.height().toInt()}",
                Modifier.padding(end = 12.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledIconButton(state::applyCrop) { Icon(Icons.Rounded.Check, "Appliquer") }
        }
        ScrollingRow(spacing = 8.dp) {
            for ((label, ratio) in RATIOS) Pill(label, mode.ratio == ratio) {
                mode.ratio = ratio
                if (ratio != null) mode.rect = CropGrab.centered(mode.width, mode.height, ratio)
            }
        }
    }
}
