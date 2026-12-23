package com.qcomtoolbox.calques.editor

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.ui.TextPrompt
import com.qcomtoolbox.calques.ui.rememberCheckerboard
import kotlin.math.roundToInt

@Composable
private fun LayerThumbnail(state: EditorState, layer: Layer, modifier: Modifier = Modifier) {
    val image by produceState<ImageBitmap?>(null, layer.content, layer.adjust) {
        value = runCatching { state.background { state.renderer.renderThumbnail(layer, state.store, 128).asImageBitmap() } }.getOrNull()
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(rememberCheckerboard(5.dp))) {
        image?.let { Image(it, null, Modifier.fillMaxSize().padding(2.dp).alpha(if (layer.visible) 1f else 0.3f)) }
    }
}

/** Colonne de vignettes flottante, du calque le plus haut au plus bas. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LayerRail(state: EditorState, onOpenSheet: () -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)),
        contentPadding = PaddingValues(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        items(state.doc.layers.asReversed(), key = { it.id }) { layer ->
            val selected = layer.id == state.selectedId
            LayerThumbnail(
                state, layer,
                Modifier
                    .animateItem()
                    .size(46.dp)
                    .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(10.dp))
                    .combinedClickable(
                        onClick = { if (selected) onOpenSheet() else state.select(layer.id) },
                        onLongClick = onOpenSheet,
                    )
                    .semantics { contentDescription = layer.name },
            )
        }
    }
}

private val ROW_HEIGHT = 68.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayersSheet(state: EditorState, onDismiss: () -> Unit) {
    var renaming by remember { mutableStateOf<Layer?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Text("Calques", Modifier.padding(start = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
        LayerList(state, onRename = { renaming = it })
    }
    renaming?.let { layer ->
        TextPrompt("Renommer le calque", layer.name, onDismiss = { renaming = null }) { name ->
            renaming = null
            state.editLayer(layer.id) { it.copy(name = name) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LayerList(state: EditorState, onRename: (Layer) -> Unit) {
    val rowPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }
    val layers = state.doc.layers.asReversed()
    // Pendant un glissement, la liste affiche un ordre provisoire validé au relâchement.
    var order by remember { mutableStateOf<List<String>?>(null) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var shift by remember { mutableFloatStateOf(0f) }
    val shown = order?.mapNotNull { id -> layers.firstOrNull { it.id == id } } ?: layers
    val current by rememberUpdatedState(shown)

    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), rememberLazyListState(), PaddingValues(bottom = 24.dp)) {
        items(shown, key = { it.id }) { layer ->
            val selected = layer.id == state.selectedId
            val isDragged = dragged == layer.id
            Row(
                Modifier
                    .then(if (isDragged) Modifier.zIndex(1f).graphicsLayer { translationY = shift } else Modifier.animateItem())
                    .fillMaxWidth()
                    .height(ROW_HEIGHT)
                    .padding(horizontal = 12.dp, vertical = 3.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        when {
                            isDragged -> MaterialTheme.colorScheme.surfaceContainerHighest
                            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            else -> Color.Transparent
                        },
                    )
                    .combinedClickable(onClick = { state.select(layer.id) }, onLongClick = { onRename(layer) }, onLongClickLabel = "Renommer")
                    .padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LayerThumbnail(state, layer, Modifier.size(48.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(layer.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(describe(layer), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val dim = MaterialTheme.colorScheme.onSurfaceVariant
                IconButton({ state.editLayer(layer.id) { it.copy(locked = !it.locked) } }) {
                    Icon(if (layer.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (layer.locked) "Déverrouiller" else "Verrouiller", tint = if (layer.locked) MaterialTheme.colorScheme.primary else dim)
                }
                IconButton({ state.editLayer(layer.id) { it.copy(visible = !it.visible) } }) {
                    Icon(if (layer.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, if (layer.visible) "Masquer" else "Afficher", tint = dim)
                }
                Icon(
                    Icons.Rounded.DragHandle,
                    "Déplacer",
                    Modifier
                        .pointerInput(layer.id) {
                            fun drop(apply: Boolean) {
                                if (apply) order?.let { state.reorder(it.asReversed()) }
                                order = null
                                dragged = null
                                shift = 0f
                            }
                            detectVerticalDragGestures(
                                onDragStart = {
                                    order = current.map { it.id }
                                    dragged = layer.id
                                    shift = 0f
                                },
                                onDragEnd = { drop(true) },
                                onDragCancel = { drop(false) },
                            ) { change, amount ->
                                change.consume()
                                shift += amount
                                val ids = order ?: return@detectVerticalDragGestures
                                val from = ids.indexOf(layer.id)
                                val to = (from + (shift / rowPx).roundToInt()).coerceIn(0, ids.lastIndex)
                                if (to != from) {
                                    order = ids.toMutableList().apply { add(to, removeAt(from)) }
                                    shift -= (to - from) * rowPx
                                }
                            }
                        }
                        .padding(12.dp),
                    tint = dim,
                )
            }
        }
    }
}

private fun describe(layer: Layer): String {
    val kind = when (val c = layer.content) {
        is Content.Raster -> "Image ${c.width} × ${c.height}"
        is Content.Text -> "Texte"
        is Content.Vector -> "Vectoriel"
        is Content.Shape -> c.kind.label
    }
    val opacity = if (layer.opacity < 0.995f) " · ${(layer.opacity * 100).roundToInt()} %" else ""
    return kind + opacity + if (layer.blend.ordinal > 0) " · ${layer.blend.label}" else ""
}
