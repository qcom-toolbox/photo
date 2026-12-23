package com.qcomtoolbox.calques.editor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterBAndW
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Interests
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Polyline
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qcomtoolbox.calques.data.ExportOptions
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.model.ShapeKind
import com.qcomtoolbox.calques.ui.Danger
import com.qcomtoolbox.calques.ui.Pill
import com.qcomtoolbox.calques.ui.ScrollingRow
import com.qcomtoolbox.calques.ui.TextPrompt
import com.qcomtoolbox.calques.ui.ToolButton
import kotlinx.coroutines.delay

/** Types proposés par le sélecteur de fichiers pour un SVG ; beaucoup de gestionnaires le déclarent mal. */
val SVG_TYPES = arrayOf("image/svg+xml", "application/xml", "text/xml", "application/gzip", "application/octet-stream")

@Composable
fun EditorScreen(state: EditorState, onClose: () -> Unit, onExport: (ExportOptions, share: Boolean) -> Unit) {
    var layersOpen by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }

    BackHandler {
        when {
            state.busy -> Unit
            state.picker != null -> state.picker = null
            state.paint != null -> state.cancelPaint()
            state.crop != null -> state.cancelCrop()
            state.panel != null -> {
                state.endLive()
                state.panel = null
            }
            state.selectedId != null -> state.select(null)
            else -> onClose()
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            TopBar(state, onClose, { renaming = true }, { layersOpen = true }, { exportOpen = true })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val railVisible = state.paint == null && state.crop == null && state.doc.layers.isNotEmpty()
                val insets = with(LocalDensity.current) {
                    Rect((if (railVisible) 80.dp else 24.dp).toPx(), 24.dp.toPx(), 24.dp.toPx(), 24.dp.toPx())
                }
                CanvasView(state, insets)
                if (railVisible) {
                    LayerRail(state, { layersOpen = true }, Modifier.align(Alignment.CenterStart).padding(start = 8.dp).heightIn(max = 420.dp))
                }
                if (state.picker != null) {
                    Text(
                        "Touchez l'image pour prélever une couleur",
                        Modifier.align(Alignment.TopCenter).padding(12.dp).clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary).padding(horizontal = 18.dp, vertical = 10.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                if (state.doc.layers.isEmpty() && state.paint == null) {
                    Text(
                        "Ajoutez une photo, un texte ou un dessin\navec les outils ci-dessous",
                        Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(16.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        color = Color.White,
                    )
                }
            }
            BottomArea(state)
        }
        if (state.busy) {
            // Les opérations brèves, comme annuler, ne doivent pas faire clignoter l'écran.
            val slow by produceState(false) {
                delay(250)
                value = true
            }
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (slow) 0.35f else 0f)).pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                },
                contentAlignment = Alignment.Center,
            ) { if (slow) CircularProgressIndicator() }
        }
    }

    if (layersOpen) LayersSheet(state) { layersOpen = false }
    if (exportOpen) ExportSheet(state.doc, { exportOpen = false }) { options, share ->
        exportOpen = false
        onExport(options, share)
    }
    if (renaming) TextPrompt("Nom du projet", state.meta.name, onDismiss = { renaming = false }) {
        renaming = false
        state.rename(it)
    }
    state.editingText?.let { id ->
        val text = (state.doc.layer(id)?.content as? Content.Text)?.text
        TextPrompt(if (text == null) "Nouveau texte" else "Modifier le texte", text ?: "", singleLine = false, onDismiss = { state.editingText = null }) {
            state.editingText = null
            if (text == null) state.addText(it) else state.setText(id, it)
        }
    }
}

@Composable
private fun TopBar(state: EditorState, onClose: () -> Unit, onRename: () -> Unit, onLayers: () -> Unit, onExport: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).statusBarsPadding().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val idle = state.paint == null && state.crop == null && !state.busy
        IconButton(onClose, enabled = idle) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour à la galerie") }
        Text(
            state.meta.name,
            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(enabled = idle, onClickLabel = "Renommer", onClick = onRename).padding(8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
        )
        IconButton(state::undo, enabled = idle && state.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, "Annuler") }
        IconButton(state::redo, enabled = idle && state.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, "Rétablir") }
        IconButton(onLayers, enabled = idle) { Icon(Icons.Rounded.Layers, "Calques") }
        Button(onExport, Modifier.padding(horizontal = 6.dp), enabled = idle, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
            Icon(Icons.Rounded.IosShare, "Exporter")
        }
    }
}

private enum class Bottom { MAIN, LAYER, PANEL, PAINT, CROP }

@Composable
private fun BottomArea(state: EditorState) {
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Box(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).navigationBarsPadding(),
    ) {
        val target = when {
            state.paint != null -> Bottom.PAINT
            state.crop != null -> Bottom.CROP
            state.panel != null -> Bottom.PANEL
            state.selected != null -> Bottom.LAYER
            else -> Bottom.MAIN
        }
        AnimatedContent(
            target,
            transitionSpec = { (fadeIn() togetherWith fadeOut()).using(SizeTransform(clip = true)) },
            label = "outils",
        ) { shown ->
            // Le contenu sortant peut ne plus avoir d'état : il disparaît alors simplement.
            when (shown) {
                Bottom.PAINT -> state.paint?.let { PaintPanel(state, it) }
                Bottom.CROP -> state.crop?.let { CropPanel(state, it) }
                Bottom.PANEL -> state.panel?.let { PanelHost(state, it) }
                Bottom.LAYER -> state.selected?.let { LayerToolbar(state, it) }
                Bottom.MAIN -> MainToolbar(state)
            }
        }
    }
}

@Composable
private fun MainToolbar(state: EditorState) {
    val resolver = LocalContext.current.contentResolver
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) {
        if (it.isNotEmpty()) state.addPhotos(resolver, it)
    }
    val pickSvg = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { state.addVector(resolver, it) }
    }
    var shapes by remember { mutableStateOf(false) }
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (shapes) ScrollingRow(spacing = 8.dp) {
            ShapeKind.entries.forEach { kind ->
                Pill(kind.label, false) {
                    shapes = false
                    state.addShape(kind)
                }
            }
        }
        ScrollingRow {
            ToolButton(Icons.Rounded.AddPhotoAlternate, "Photo") { pickPhotos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            ToolButton(Icons.Rounded.TextFields, "Texte") { state.editingText = "" }
            ToolButton(Icons.Rounded.Brush, "Dessin") { state.startDrawing() }
            ToolButton(Icons.Rounded.Interests, "Formes", selected = shapes) { shapes = !shapes }
            ToolButton(Icons.Rounded.Polyline, "SVG") { pickSvg.launch(SVG_TYPES) }
            ToolButton(Icons.Rounded.CropFree, "Toile") { state.panel = Panel.CANVAS }
        }
    }
}

@Composable
private fun LayerToolbar(state: EditorState, layer: Layer) {
    val resolver = LocalContext.current.contentResolver
    val replace = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { state.replacePhoto(resolver, it) } }
    val id = layer.id
    ScrollingRow(Modifier.padding(vertical = 8.dp)) {
        if (layer.locked) {
            ToolButton(Icons.Rounded.Layers, "Déverrouiller") { state.editLayer(id) { it.copy(locked = false) } }
            return@ScrollingRow
        }
        when (layer.content) {
            is Content.Text -> ToolButton(Icons.Rounded.Edit, "Texte") { state.panel = Panel.TEXT }
            is Content.Shape -> ToolButton(Icons.Rounded.Interests, "Forme") { state.panel = Panel.SHAPE }
            is Content.Vector -> ToolButton(Icons.Rounded.Polyline, "Vecteur") { state.panel = Panel.VECTOR }
            is Content.Raster -> {
                ToolButton(Icons.Rounded.ContentCut, "Détourer") { state.startPaint(id, cut = true) }
                ToolButton(Icons.Rounded.Brush, "Dessiner") { state.startPaint(id, cut = false) }
                ToolButton(Icons.Rounded.Crop, "Rogner") { state.startCrop(layer) }
            }
        }
        ToolButton(Icons.Rounded.OpenWith, "Placement") { state.panel = Panel.ARRANGE }
        ToolButton(Icons.Rounded.Tune, "Couleurs") { state.panel = Panel.COLOR }
        ToolButton(Icons.Rounded.FilterBAndW, "Ombre") { state.panel = Panel.SHADOW }
        ToolButton(Icons.Rounded.Opacity, "Fusion") { state.panel = Panel.BLEND }
        if (layer.content is Content.Raster) {
            ToolButton(Icons.Rounded.PhotoLibrary, "Remplacer") { replace.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
        } else {
            ToolButton(Icons.Rounded.Grain, "Pixelliser") { state.rasterize(id) }
        }
        if (state.doc.layers.firstOrNull()?.id != id) ToolButton(Icons.Rounded.MergeType, "Fusionner") { state.mergeDown(id) }
        ToolButton(Icons.Rounded.AutoAwesomeMosaic, "Dupliquer") { state.duplicate(id) }
        ToolButton(Icons.Rounded.Delete, "Supprimer", tint = Danger) { state.delete(id) }
    }
}
