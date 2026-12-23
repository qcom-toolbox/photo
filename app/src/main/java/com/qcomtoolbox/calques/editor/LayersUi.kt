package com.qcomtoolbox.calques.editor

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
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

private val RAIL_ITEM = 46.dp
private val RAIL_GAP = 5.dp

/**
 * Colonne de vignettes flottante, du calque le plus haut au plus bas. Un appui long puis un
 * glissement change la hauteur du calque ; la toile suit en direct.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LayerRail(state: EditorState, onOpenSheet: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val stepPx = with(density) { (RAIL_ITEM + RAIL_GAP).toPx() }
    val scrollPx = with(density) { 5.dp.toPx() }
    val list = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    var dragged by remember { mutableStateOf<String?>(null) }
    var shift by remember { mutableFloatStateOf(0f) }
    var edge by remember { mutableIntStateOf(0) }

    /** Échange le calque avec ses voisins dès que le doigt a dépassé la moitié d'une vignette. */
    fun settle(id: String) {
        val layers = state.doc.layers
        // Positions à l'écran : la liste est affichée à l'envers du document.
        val from = layers.asReversed().indexOfFirst { it.id == id }
        val visible = list.layoutInfo.visibleItemsInfo
        if (from < 0 || visible.isEmpty()) return
        // Une vignette sortie de la zone visible serait détruite, et le geste interrompu.
        val to = (from + (shift / stepPx).roundToInt()).coerceIn(visible.first().index, visible.last().index)
        if (to == from) return
        // Sans cela, la liste suivrait le calque déplacé au lieu de rester en place.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        state.moveLive(id, layers.lastIndex - to)
        shift -= (to - from) * stepPx
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    /** -1 ou 1 quand le calque tenu dépasse le haut ou le bas de la barre, sinon 0. */
    fun edgeOf(id: String): Int {
        val info = list.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull() ?: return 0
        // Calculé d'après le rang, car la mise en page peut dater d'avant le dernier échange.
        val index = state.doc.layers.asReversed().indexOfFirst { it.id == id }
        val top = first.offset + (index - first.index) * stepPx + shift
        return when {
            top < info.viewportStartOffset -> -1
            top + first.size > info.viewportEndOffset - info.afterContentPadding -> 1
            else -> 0
        }
    }

    // Au bord, la liste défile pour atteindre les calques hors de vue, jusqu'au bout.
    LaunchedEffect(dragged, edge) {
        val id = dragged ?: return@LaunchedEffect
        while (edge != 0) {
            withFrameNanos { }
            val scrolled = list.scrollBy(edge * scrollPx)
            if (scrolled == 0f) break
            shift += scrolled
            settle(id)
        }
    }

    LazyColumn(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)),
        state = list,
        contentPadding = PaddingValues(RAIL_GAP),
        verticalArrangement = Arrangement.spacedBy(RAIL_GAP),
        userScrollEnabled = dragged == null,
    ) {
        items(state.doc.layers.asReversed(), key = { it.id }) { layer ->
            val selected = layer.id == state.selectedId
            val isDragged = dragged == layer.id
            Box(
                if (isDragged) {
                    Modifier.zIndex(1f).graphicsLayer {
                        translationY = shift
                        scaleX = 1.12f
                        scaleY = 1.12f
                    }
                } else {
                    Modifier.animateItem()
                },
            ) {
                LayerThumbnail(
                    state, layer,
                    Modifier
                        .size(RAIL_ITEM)
                        .border(2.dp, if (selected || isDragged) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(10.dp))
                        // Retient le toucher après un appui long, pour qu'il ne compte pas comme un clic.
                        .combinedClickable(
                            onClick = { if (selected) onOpenSheet() else state.select(layer.id) },
                            onLongClick = {},
                            hapticFeedbackEnabled = false,
                        )
                        // En dernier, pour recevoir les mouvements avant le clic, qui les consomme.
                        .pointerInput(layer.id) {
                            var moved = false
                            fun drop() {
                                state.endLive()
                                dragged = null
                                shift = 0f
                                edge = 0
                            }
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    state.endLive()
                                    moved = false
                                    shift = 0f
                                    dragged = layer.id
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDragEnd = {
                                    drop()
                                    if (!moved) onOpenSheet()
                                },
                                onDragCancel = ::drop,
                            ) { change, amount ->
                                change.consume()
                                moved = true
                                shift += amount.y
                                settle(layer.id)
                                edge = edgeOf(layer.id)
                            }
                        }
                        .semantics {
                            contentDescription = layer.name
                            fun move(by: Int): Boolean {
                                val at = state.doc.layers.indexOfFirst { it.id == layer.id }
                                if (at + by !in state.doc.layers.indices) return false
                                state.moveLive(layer.id, at + by)
                                state.endLive()
                                return true
                            }
                            customActions = listOf(
                                CustomAccessibilityAction("Monter d'un niveau") { move(1) },
                                CustomAccessibilityAction("Descendre d'un niveau") { move(-1) },
                            )
                        },
                )
            }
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
