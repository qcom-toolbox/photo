package com.qcomtoolbox.calques.editor

import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.qcomtoolbox.calques.image.Stroke as PaintStroke
import com.qcomtoolbox.calques.image.extend
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.model.Transform
import com.qcomtoolbox.calques.ui.Accent
import com.qcomtoolbox.calques.ui.Danger
import com.qcomtoolbox.calques.ui.rememberCheckerboard
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Handle(val icon: ImageVector, val x: Int, val y: Int) {
    DELETE(Icons.Rounded.Close, -1, -1),
    ROTATE(Icons.Rounded.Rotate90DegreesCw, 1, -1),
    DUPLICATE(Icons.Rounded.ContentCopy, -1, 1),
    SCALE(Icons.Rounded.OpenInFull, 1, 1),
    STRETCH_X(Icons.Rounded.SwapHoriz, 1, 0),
    STRETCH_Y(Icons.Rounded.SwapVert, 0, 1);

    val isButton get() = this == DELETE || this == DUPLICATE
}

/** Cadre de sélection à l'écran : centre, demi-côtés et rotation. */
class SelectionFrame(val center: Offset, val halfW: Float, val halfH: Float, val rotation: Float, private val minHalf: Float) {
    private fun rotated(x: Float, y: Float): Offset {
        val a = rotation * PI.toFloat() / 180
        return center + Offset(x * cos(a) - y * sin(a), x * sin(a) + y * cos(a))
    }

    fun corner(x: Int, y: Int) = rotated(x * halfW, y * halfH)

    /** Les poignées gardent un écart minimal pour rester utilisables sur un petit calque. */
    fun handle(h: Handle) = rotated(h.x * max(halfW, minHalf), h.y * max(halfH, minHalf))

    /** Point de l'écran exprimé dans les axes du cadre. */
    fun local(p: Offset): Offset {
        val a = -rotation * PI.toFloat() / 180
        val d = p - center
        return Offset(d.x * cos(a) - d.y * sin(a), d.x * sin(a) + d.y * cos(a))
    }

    fun contains(p: Offset, slop: Float) = local(p).let { abs(it.x) <= halfW + slop && abs(it.y) <= halfH + slop }
}

fun selectionFrame(state: EditorState, layer: Layer, minHalf: Float): SelectionFrame {
    val s = state.renderer.size(layer.content)
    val t = layer.transform
    val v = state.viewport
    return SelectionFrame(
        v.toScreen(Offset(t.cx, t.cy)), s.width * t.scaleX * v.zoom / 2, s.height * t.scaleY * v.zoom / 2, t.rotation, minHalf,
    )
}

/** Calque visible sous le doigt, en ignorant les zones transparentes des images. */
fun hitTest(state: EditorState, screen: Offset, slop: Float): Layer? {
    val p = state.viewport.toDoc(screen)
    return state.doc.layers.asReversed().firstOrNull { layer ->
        if (!layer.visible || layer.locked) return@firstOrNull false
        val inverse = Matrix()
        if (!state.renderer.matrix(layer).invert(inverse)) return@firstOrNull false
        val point = floatArrayOf(p.x, p.y).also { inverse.mapPoints(it) }
        val s = state.renderer.size(layer.content)
        val reach = slop / state.viewport.zoom / ((layer.transform.scaleX + layer.transform.scaleY) / 2)
        val content = layer.content
        val isSmall = content !is Content.Raster
        val margin = if (isSmall) reach else 0f
        if (point[0] < -margin || point[1] < -margin || point[0] > s.width + margin || point[1] > s.height + margin) return@firstOrNull false
        val bitmap = (content as? Content.Raster)?.let { state.store.bitmap(it.asset) } ?: return@firstOrNull true
        (-2..2).any { dx ->
            (-2..2).any { dy ->
                val x = (point[0] + dx * reach / 2).roundToInt()
                val y = (point[1] + dy * reach / 2).roundToInt()
                x in 0 until bitmap.width && y in 0 until bitmap.height && bitmap.getPixel(x, y) ushr 24 > 20
            }
        }
    }
}

@Composable
fun CanvasView(state: EditorState, insets: Rect, modifier: Modifier = Modifier) {
    val checker = rememberCheckerboard()
    val haptics = LocalHapticFeedback.current
    val icons = Handle.entries.associateWith { rememberVectorPainter(it.icon) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var guides by remember { mutableStateOf(Guides()) }
    val doc = state.displayed
    val density = LocalDensity.current
    val minHalf = with(density) { 34.dp.toPx() }
    remember(size, insets, doc.width, doc.height) {
        state.viewport.layout(
            Rect(insets.left, insets.top, size.width - insets.right, size.height - insets.bottom), doc.width, doc.height,
        )
    }

    Canvas(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .testTag("canvas")
            .onSizeChanged { size = it }
            .pointerInput(state) {
                editorGestures(state, minHalf, { guides = it }) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
            },
    ) {
        val shown = state.displayed
        val v = state.viewport
        val origin = v.offset
        val extent = Size(shown.width * v.zoom, shown.height * v.zoom)
        drawRect(checker, origin, extent)
        val paint = state.paint
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val save = native.save()
            native.translate(origin.x, origin.y)
            native.scale(v.zoom, v.zoom)
            state.renderer.drawDocument(
                native, shown, state.store,
                paint?.let { mode ->
                    { layer, target ->
                        (layer.id == mode.layer.id && mode.revision >= 0).also { if (it) mode.session.draw(target, mode.live) }
                    }
                },
            )
            native.restoreToCount(save)
        }
        paint?.let { drawLasso(state, it) }
        val crop = state.crop
        val selected = state.selected
        when {
            crop != null -> drawCrop(state, crop)
            paint == null && selected != null -> {
                drawGuides(state, guides, origin, extent)
                drawSelection(selectionFrame(state, selected, minHalf), selected.locked, icons)
            }
        }
    }
}

private data class Guides(val x: Float? = null, val y: Float? = null)

// --- Dessin de l'habillage -------------------------------------------------------------------

private fun DrawScope.drawGuides(state: EditorState, guides: Guides, origin: Offset, extent: Size) {
    val stroke = 1.5.dp.toPx()
    guides.x?.let {
        val x = state.viewport.toScreen(Offset(it, 0f)).x
        drawLine(Accent, Offset(x, origin.y), Offset(x, origin.y + extent.height), stroke)
    }
    guides.y?.let {
        val y = state.viewport.toScreen(Offset(0f, it)).y
        drawLine(Accent, Offset(origin.x, y), Offset(origin.x + extent.width, y), stroke)
    }
}

private fun DrawScope.drawSelection(frame: SelectionFrame, locked: Boolean, icons: Map<Handle, VectorPainter>) {
    val outline = Path().apply {
        val a = frame.corner(-1, -1)
        moveTo(a.x, a.y)
        for ((x, y) in listOf(1 to -1, 1 to 1, -1 to 1)) frame.corner(x, y).let { lineTo(it.x, it.y) }
        close()
    }
    drawPath(outline, Color.Black.copy(alpha = 0.45f), style = Stroke(3.5.dp.toPx()))
    drawPath(outline, Accent, style = Stroke(1.75.dp.toPx(), pathEffect = if (locked) PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) else null))
    if (locked) return
    for (h in Handle.entries) {
        val c = frame.handle(h)
        val radius = 13.dp.toPx()
        drawCircle(Color.Black.copy(alpha = 0.35f), radius + 1.5.dp.toPx(), c)
        drawCircle(if (h == Handle.DELETE) Danger else Accent, radius, c)
        val side = 16.dp.toPx()
        rotate(frame.rotation, c) {
            translate(c.x - side / 2, c.y - side / 2) {
                with(icons.getValue(h)) { draw(Size(side, side), colorFilter = ColorFilter.tint(Color(0xFF14181A))) }
            }
        }
    }
}

private fun DrawScope.drawLasso(state: EditorState, mode: PaintMode) {
    if (mode.lasso.size < 2) return
    val matrix = state.renderer.matrix(mode.layer)
    val path = Path()
    mode.lasso.forEachIndexed { i, p ->
        val q = floatArrayOf(p.x, p.y).also { matrix.mapPoints(it) }
        val s = state.viewport.toScreen(Offset(q[0], q[1]))
        if (i == 0) path.moveTo(s.x, s.y) else path.lineTo(s.x, s.y)
    }
    drawPath(path, Color.Black, style = Stroke(3.dp.toPx()))
    drawPath(path, Accent, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f))))
}

/** Repère du recadrage (document, ou pixels du calque) vers l'écran. */
private fun cropMatrix(state: EditorState, crop: CropMode): Matrix =
    (crop.layer?.let { state.renderer.matrix(it) } ?: Matrix()).apply {
        postScale(state.viewport.zoom, state.viewport.zoom)
        postTranslate(state.viewport.offset.x, state.viewport.offset.y)
    }

private fun DrawScope.drawCrop(state: EditorState, crop: CropMode) {
    val m = cropMatrix(state, crop)
    val r = crop.rect
    fun at(x: Float, y: Float) = floatArrayOf(x, y).also { m.mapPoints(it) }.let { Offset(it[0], it[1]) }
    fun x(f: Float) = r.left + r.width() * f
    fun y(f: Float) = r.top + r.height() * f
    val corners = listOf(at(r.left, r.top), at(r.right, r.top), at(r.right, r.bottom), at(r.left, r.bottom))
    val frame = Path().apply {
        moveTo(corners[0].x, corners[0].y)
        corners.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    val shade = Path().apply {
        addRect(Rect(Offset.Zero, size))
        op(this, frame, androidx.compose.ui.graphics.PathOperation.Difference)
    }
    drawPath(shade, Color.Black.copy(alpha = 0.65f))
    val thin = Color.White.copy(alpha = 0.4f)
    for (f in listOf(1 / 3f, 2 / 3f)) {
        drawLine(thin, at(x(f), r.top), at(x(f), r.bottom), 1.dp.toPx())
        drawLine(thin, at(r.left, y(f)), at(r.right, y(f)), 1.dp.toPx())
    }
    drawPath(frame, Accent, style = Stroke(2.dp.toPx()))
    for (c in corners) drawCircle(Accent, 9.dp.toPx(), c)
    for (c in listOf(at(x(.5f), r.top), at(x(.5f), r.bottom), at(r.left, y(.5f)), at(r.right, y(.5f)))) drawCircle(Accent, 6.dp.toPx(), c)
}

// --- Gestes ----------------------------------------------------------------------------------

/** Suivi d'un toucher, du premier doigt posé au dernier levé. */
private class Touch(val start: Offset, val slop: Float) {
    var moved = false
    var fingers = 1
}

/** Appelle [onEvent] jusqu'à ce que tous les doigts soient levés. */
private suspend fun AwaitPointerEventScope.track(touch: Touch, onEvent: (PointerEvent) -> Unit) {
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.count { it.pressed }
        if (pressed == 0) {
            event.changes.forEach { it.consume() }
            return
        }
        touch.fingers = max(touch.fingers, pressed)
        if (pressed > 1 || event.changes.any { (it.position - touch.start).getDistance() > touch.slop }) touch.moved = true
        onEvent(event)
        event.changes.forEach { if (it.positionChanged()) it.consume() }
    }
}

private suspend fun PointerInputScope.editorGestures(
    state: EditorState,
    minHalf: Float,
    onGuides: (Guides) -> Unit,
    onSnap: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    down.consume()
    if (state.busy) return@awaitEachGesture
    val slop = viewConfiguration.touchSlop
    val start = down.position
    val touch = Touch(start, slop)

    fun navigate(event: PointerEvent) {
        val centroid = event.calculateCentroid(useCurrent = false)
        if (centroid != Offset.Unspecified) state.viewport.gesture(centroid, event.calculatePan(), event.calculateZoom())
    }

    state.picker?.let { pick ->
        track(touch) { if (it.changes.count { c -> c.pressed } > 1) navigate(it) }
        if (touch.fingers == 1) {
            val p = state.viewport.toDoc(start)
            state.picker = null
            pick(state.sampleColor(p.x, p.y))
        }
        return@awaitEachGesture
    }

    state.paint?.let { mode ->
        paintGesture(state, mode, touch, ::navigate)
        return@awaitEachGesture
    }

    state.crop?.let { crop ->
        val grab = CropGrab.at(cropMatrix(state, crop), crop, start, 32.dp.toPx())
        val inverse = Matrix().also { cropMatrix(state, crop).invert(it) }
        val initial = RectF(crop.rect)
        track(touch) { event ->
            val change = event.changes.first()
            val d = change.position - start
            val v = floatArrayOf(d.x, d.y).also { inverse.mapVectors(it) }
            grab?.let { crop.rect = it.move(initial, v[0], v[1], crop.width, crop.height, crop.ratio) }
        }
        return@awaitEachGesture
    }

    val layer = state.selected?.takeIf { !it.locked }
    val frame = layer?.let { selectionFrame(state, it, minHalf) }
    val handle = frame?.let { f ->
        Handle.entries.map { it to (f.handle(it) - start).getDistance() }.filter { it.second <= 24.dp.toPx() }.minByOrNull { it.second }?.first
    }

    if (layer != null && handle != null) {
        val initial = layer.transform
        val from = frame.local(start)
        var snapped = false
        track(touch) { event ->
            if (!touch.moved || handle.isButton) return@track
            val p = event.changes.first().position
            val local = frame.local(p)
            val next = when (handle) {
                Handle.SCALE -> {
                    val k = (local.getDistance() / from.getDistance().coerceAtLeast(1f))
                    initial.scaledBy(k, k)
                }
                Handle.STRETCH_X -> initial.scaledBy(abs(local.x) / abs(from.x).coerceAtLeast(1f), 1f)
                Handle.STRETCH_Y -> initial.scaledBy(1f, abs(local.y) / abs(from.y).coerceAtLeast(1f))
                else -> {
                    val a = p - frame.center
                    val b = start - frame.center
                    val delta = (atan2(a.y, a.x) - atan2(b.y, b.x)) * 180 / PI.toFloat()
                    val (angle, snap) = snapAngle(initial.rotation + delta)
                    if (snap && !snapped) onSnap()
                    snapped = snap
                    initial.copy(rotation = angle)
                }
            }
            state.liveLayer(layer.id) { it.copy(transform = next) }
        }
        state.endLive()
        if (!touch.moved) when (handle) {
            Handle.DELETE -> state.delete(layer.id)
            Handle.DUPLICATE -> state.duplicate(layer.id)
            else -> Unit
        }
        return@awaitEachGesture
    }

    if (layer != null && frame != null && frame.contains(start, 12.dp.toPx())) {
        // Position « libre » du geste, sans l'aimantation, pour pouvoir s'en décoller.
        var free = layer.transform
        val half = state.renderer.bounds(layer).let { Offset(it.width() / 2, it.height() / 2) }
        var last = Guides()
        track(touch) { event ->
            if (!touch.moved) return@track
            val zoom = state.viewport.zoom
            val pan = event.calculatePan() / zoom
            val k = event.calculateZoom()
            val rotation = event.calculateRotation()
            free = free.scaledBy(k, k).let { it.copy(cx = it.cx + pan.x, cy = it.cy + pan.y, rotation = it.rotation + rotation) }
            var next = free.copy(rotation = if (touch.fingers > 1) snapAngle(free.rotation).first else free.rotation)
            var guides = Guides()
            if (touch.fingers == 1) {
                val reach = 7.dp.toPx() / zoom
                val x = snapAxis(free.cx, half.x, state.doc.width.toFloat(), reach)
                val y = snapAxis(free.cy, half.y, state.doc.height.toFloat(), reach)
                next = next.copy(cx = x?.first ?: free.cx, cy = y?.first ?: free.cy)
                guides = Guides(x?.second, y?.second)
            }
            if (guides != last) {
                if (guides.x != null && guides.x != last.x || guides.y != null && guides.y != last.y) onSnap()
                last = guides
                onGuides(guides)
            }
            state.liveLayer(layer.id) { it.copy(transform = next) }
        }
        state.endLive()
        onGuides(Guides())
        if (!touch.moved) {
            // Un toucher sur un calque situé au-dessus de la sélection le sélectionne ; sinon on édite.
            val hit = hitTest(state, start, slop)
            if (hit != null && hit.id != layer.id) {
                state.select(hit.id)
            } else {
                state.panel = when (layer.content) {
                    is Content.Text -> Panel.TEXT
                    is Content.Shape -> Panel.SHAPE
                    is Content.Vector -> Panel.VECTOR
                    is Content.Raster -> state.panel
                }
            }
        }
        return@awaitEachGesture
    }

    track(touch) { if (touch.moved) navigate(it) }
    if (!touch.moved) state.select(hitTest(state, start, slop)?.id)
}

private suspend fun AwaitPointerEventScope.paintGesture(
    state: EditorState,
    mode: PaintMode,
    touch: Touch,
    navigate: (PointerEvent) -> Unit,
) {
    val start = touch.start
    val inverse = state.paintInverse(mode)
    fun toImage(p: Offset): PointF {
        val d = state.viewport.toDoc(p)
        val q = floatArrayOf(d.x, d.y).also { inverse.mapPoints(it) }
        return PointF(q[0], q[1])
    }
    val stroke: PaintStroke? = state.newStroke(mode)
    val lasso = if (mode.action.isLasso) mutableListOf(toImage(start)) else null
    stroke?.points?.add(toImage(start))
    val step = inverse.mapRadius(1.5f / state.viewport.zoom)
    mode.live = stroke
    mode.revision++
    track(touch) { event ->
        // Un deuxième doigt transforme le geste en déplacement de la vue et abandonne le trait.
        if (touch.fingers > 1) {
            mode.live = null
            mode.lasso = emptyList()
            navigate(event)
            return@track
        }
        val change = event.changes.first()
        for (h in change.historical) {
            stroke?.extend(toImage(h.position), step)
            lasso?.add(toImage(h.position))
        }
        stroke?.extend(toImage(change.position), step)
        lasso?.let {
            it.add(toImage(change.position))
            mode.lasso = it.toList()
        }
        mode.revision++
    }
    if (touch.fingers > 1) return
    when {
        stroke != null -> state.commitStroke(mode, stroke)
        lasso != null -> state.commitLasso(mode, lasso)
        else -> toImage(start).let { state.paintTap(mode, it.x.toInt(), it.y.toInt()) }
    }
}

private fun Transform.scaledBy(kx: Float, ky: Float) = copy(
    scaleX = (scaleX * kx).coerceIn(0.005f, 200f),
    scaleY = (scaleY * ky).coerceIn(0.005f, 200f),
)

internal fun snapAngle(angle: Float): Pair<Float, Boolean> {
    val a = ((angle % 360) + 360) % 360
    val nearest = (a / 45).roundToInt() * 45f
    return if (abs(a - nearest) < 3.5f) (nearest % 360) to true else a to false
}

/** Aimante le centre ou un bord ; renvoie la nouvelle position et celle du repère à afficher. */
internal fun snapAxis(center: Float, half: Float, size: Float, reach: Float): Pair<Float, Float>? =
    listOf(size / 2 to size / 2, half to 0f, size - half to size)
        .map { it to abs(it.first - center) }
        .filter { it.second < reach }
        .minByOrNull { it.second }?.first

/** Côtés du cadre de recadrage saisis par le doigt ; tous à la fois pour le déplacer. */
internal class CropGrab(private val x: Int, private val y: Int) {
    fun move(from: RectF, dx: Float, dy: Float, w: Float, h: Float, ratio: Float?): RectF {
        val r = RectF(from)
        if (x == 0 && y == 0) {
            r.offset(dx.coerceIn(-from.left, w - from.right), dy.coerceIn(-from.top, h - from.bottom))
            return r
        }
        val least = max(4f, minOf(w, h) * 0.02f).coerceAtMost(minOf(from.width(), from.height()))
        if (x < 0) r.left = (from.left + dx).coerceIn(0f, from.right - least)
        if (x > 0) r.right = (from.right + dx).coerceIn(from.left + least, w)
        if (y < 0) r.top = (from.top + dy).coerceIn(0f, from.bottom - least)
        if (y > 0) r.bottom = (from.bottom + dy).coerceIn(from.top + least, h)
        return if (ratio == null) r else constrain(r, w, h, ratio)
    }

    /** Impose le rapport largeur/hauteur en gardant fixe le côté opposé à celui qu'on tire. */
    private fun constrain(r: RectF, w: Float, h: Float, ratio: Float): RectF {
        val anchorX = if (x < 0) r.right else if (x > 0) r.left else r.centerX()
        val anchorY = if (y < 0) r.bottom else if (y > 0) r.top else r.centerY()
        val roomX = if (x < 0) anchorX else if (x > 0) w - anchorX else 2 * minOf(anchorX, w - anchorX)
        val roomY = if (y < 0) anchorY else if (y > 0) h - anchorY else 2 * minOf(anchorY, h - anchorY)
        val wanted = if (y == 0) r.width() else if (x == 0) r.height() * ratio else max(r.width(), r.height() * ratio)
        val width = minOf(wanted, roomX, roomY * ratio)
        val height = width / ratio
        val left = if (x < 0) anchorX - width else if (x > 0) anchorX else anchorX - width / 2
        val top = if (y < 0) anchorY - height else if (y > 0) anchorY else anchorY - height / 2
        return RectF(left, top, left + width, top + height)
    }

    companion object {
        fun at(m: Matrix, crop: CropMode, p: Offset, reach: Float): CropGrab? {
            val r = crop.rect
            val candidates = (-1..1).flatMap { x -> (-1..1).map { y -> x to y } }.filter { it != 0 to 0 }.map { (x, y) ->
                val q = floatArrayOf(r.centerX() + x * r.width() / 2, r.centerY() + y * r.height() / 2).also { m.mapPoints(it) }
                CropGrab(x, y) to (Offset(q[0], q[1]) - p).getDistance()
            }
            candidates.filter { it.second < reach }.minByOrNull { it.second }?.let { return it.first }
            val inverse = Matrix().also { m.invert(it) }
            val q = floatArrayOf(p.x, p.y).also { inverse.mapPoints(it) }
            return if (r.contains(q[0], q[1])) CropGrab(0, 0) else null
        }

        /** Plus grand cadre centré au rapport demandé. */
        fun centered(w: Float, h: Float, ratio: Float?): RectF {
            if (ratio == null) return RectF(0f, 0f, w, h)
            val width = minOf(w, h * ratio)
            val height = width / ratio
            return RectF((w - width) / 2, (h - height) / 2, (w + width) / 2, (h + height) / 2)
        }
    }
}
