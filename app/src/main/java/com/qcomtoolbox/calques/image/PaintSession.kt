package com.qcomtoolbox.calques.image

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import com.qcomtoolbox.calques.model.ShapeKind
import com.qcomtoolbox.calques.render.shapePath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class PaintTool(val isErasing: Boolean = false, val isShape: Boolean = false) {
    PEN, MARKER, NEON,
    LINE(isShape = true), ARROW(isShape = true), RECTANGLE(isShape = true), ELLIPSE(isShape = true),
    ERASER(isErasing = true),
    RESTORE,
}

/** Geste en cours, en pixels de l'image retouchée. */
class Stroke(
    val tool: PaintTool,
    val color: Int,
    val width: Float,
    val opacity: Float,
    /** De 0 (bord net) à 1 (très diffus). */
    val softness: Float,
) {
    val points = mutableListOf<PointF>()

    fun path(): Path {
        val path = Path()
        val first = points.firstOrNull() ?: return path
        val last = points.last()
        if (tool.isShape && points.size > 1) {
            val l = minOf(first.x, last.x)
            val t = minOf(first.y, last.y)
            val r = maxOf(first.x, last.x)
            val b = maxOf(first.y, last.y)
            when (tool) {
                PaintTool.RECTANGLE -> path.addPath(shapePath(ShapeKind.RECTANGLE, l, t, r, b, 0f))
                PaintTool.ELLIPSE -> path.addPath(shapePath(ShapeKind.ELLIPSE, l, t, r, b, 0f))
                else -> {
                    path.moveTo(first.x, first.y)
                    path.lineTo(last.x, last.y)
                    if (tool == PaintTool.ARROW) {
                        val angle = atan2(last.y - first.y, last.x - first.x)
                        val head = maxOf(width * 3, hypot(last.x - first.x, last.y - first.y) * 0.15f)
                        for (side in listOf(-1, 1)) {
                            val a = angle + side * (PI * 5 / 6).toFloat()
                            path.moveTo(last.x, last.y)
                            path.lineTo(last.x + cos(a) * head, last.y + sin(a) * head)
                        }
                    }
                }
            }
            return path
        }
        path.moveTo(first.x, first.y)
        if (points.size == 1) {
            path.lineTo(first.x + 0.01f, first.y)
            return path
        }
        // Courbes passant par le milieu de chaque segment : le tracé reste lisse à main levée.
        for (i in 1 until points.size) {
            val p = points[i - 1]
            val q = points[i]
            path.quadTo(p.x, p.y, (p.x + q.x) / 2, (p.y + q.y) / 2)
        }
        path.lineTo(last.x, last.y)
        return path
    }
}

/**
 * Retouche d'une image : pinceaux, gomme, restauration, baguette et lasso, avec son propre
 * historique. L'image d'origine n'est jamais touchée, on travaille sur une copie.
 */
class PaintSession(source: Bitmap, private val original: Bitmap?) {
    val bitmap: Bitmap = source.copy(Bitmap.Config.ARGB_8888, true)
    private val canvas = Canvas(bitmap)

    private class Patch(val left: Int, val top: Int, val pixels: Bitmap)

    private val undo = ArrayDeque<Patch>()
    private val redo = ArrayDeque<Patch>()
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    var isModified = false
        private set

    /** Dessine l'image avec le geste en cours. */
    fun draw(target: Canvas, live: Stroke?) {
        target.drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        live?.let { drawStroke(target, it) }
    }

    fun commit(stroke: Stroke) {
        if (stroke.points.isEmpty()) return
        val bounds = RectF()
        stroke.path().computeBounds(bounds, true)
        val spread = stroke.width * 2.5f + 4
        bounds.inset(-spread, -spread)
        edit(Rect().also { bounds.roundOut(it) }) { drawStroke(canvas, stroke) }
    }

    fun erase(x: Int, y: Int, tolerance: Int, contiguous: Boolean) = select(x, y, tolerance, contiguous) { argb, mask ->
        FloodFill.erase(argb, bitmap.width, bitmap.height, mask)
    }

    fun fill(x: Int, y: Int, tolerance: Int, color: Int) = select(x, y, tolerance, true) { argb, mask ->
        FloodFill.fill(argb, bitmap.width, bitmap.height, mask, color)
    }

    private fun select(x: Int, y: Int, tolerance: Int, contiguous: Boolean, action: (IntArray, BooleanArray) -> Unit) {
        val w = bitmap.width
        val h = bitmap.height
        if (x !in 0 until w || y !in 0 until h) return
        val argb = IntArray(w * h)
        bitmap.getPixels(argb, 0, w, 0, 0, w, h)
        val mask = FloodFill.select(argb, w, h, x, y, tolerance, contiguous)
        action(argb, mask)
        edit(Rect(0, 0, w, h)) { bitmap.setPixels(argb, 0, w, 0, 0, w, h) }
    }

    /** Efface l'intérieur du contour, ou tout le reste si [keepInside]. */
    fun lasso(points: List<PointF>, keepInside: Boolean) {
        if (points.size < 3) return
        val path = Path().apply {
            moveTo(points[0].x, points[0].y)
            for (p in points.drop(1)) lineTo(p.x, p.y)
            close()
            if (keepInside) toggleInverseFillType()
        }
        edit(Rect(0, 0, bitmap.width, bitmap.height)) {
            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.CLEAR })
        }
    }

    fun undo() = swap(undo, redo)
    fun redo() = swap(redo, undo)

    private fun swap(from: ArrayDeque<Patch>, to: ArrayDeque<Patch>) {
        val patch = from.removeLastOrNull() ?: return
        to.addLast(snapshot(Rect(patch.left, patch.top, patch.left + patch.pixels.width, patch.top + patch.pixels.height)))
        canvas.drawBitmap(patch.pixels, patch.left.toFloat(), patch.top.toFloat(), Paint().apply { blendMode = BlendMode.SRC })
    }

    private fun edit(area: Rect, action: () -> Unit) {
        if (!area.intersect(0, 0, bitmap.width, bitmap.height)) return
        undo.addLast(snapshot(area))
        redo.clear()
        var memory = undo.sumOf { it.pixels.allocationByteCount.toLong() }
        while (undo.size > 1 && memory > MAX_HISTORY_BYTES) memory -= undo.removeFirst().pixels.allocationByteCount
        action()
        isModified = true
    }

    private fun snapshot(r: Rect): Patch {
        val copy = Bitmap.createBitmap(r.width(), r.height(), Bitmap.Config.ARGB_8888)
        Canvas(copy).drawBitmap(bitmap, -r.left.toFloat(), -r.top.toFloat(), null)
        return Patch(r.left, r.top, copy)
    }

    private fun drawStroke(target: Canvas, s: Stroke) {
        val path = s.path()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = if (s.tool == PaintTool.MARKER) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = s.width * (1 - s.softness * 0.5f)
            color = s.color
            alpha = (s.opacity * Color.alpha(s.color)).toInt().coerceIn(0, 255)
            if (s.softness > 0.02f) maskFilter = BlurMaskFilter(maxOf(0.5f, s.width * s.softness * 0.35f), BlurMaskFilter.Blur.NORMAL)
        }
        when (s.tool) {
            PaintTool.ERASER -> {
                paint.color = Color.BLACK
                paint.alpha = (s.opacity * 255).toInt()
                paint.blendMode = BlendMode.DST_OUT
            }
            PaintTool.RESTORE -> {
                val image = original ?: return
                paint.color = Color.BLACK
                paint.shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(
                        Matrix().apply { setScale(bitmap.width / image.width.toFloat(), bitmap.height / image.height.toFloat()) },
                    )
                }
            }
            PaintTool.NEON -> {
                val glow = Paint(paint).apply {
                    maskFilter = BlurMaskFilter(maxOf(0.5f, s.width * 0.6f), BlurMaskFilter.Blur.NORMAL)
                }
                target.drawPath(path, glow)
                paint.maskFilter = null
                paint.strokeWidth = s.width * 0.45f
                target.drawPath(path, paint)
                paint.color = Color.WHITE
                paint.alpha = (s.opacity * 230).toInt()
                paint.strokeWidth = s.width * 0.2f
            }
            PaintTool.MARKER -> paint.alpha = paint.alpha * 45 / 100
            else -> Unit
        }
        target.drawPath(path, paint)
    }

    private companion object {
        const val MAX_HISTORY_BYTES = 220_000_000L
    }
}

/** Ajoute [p] si le doigt a assez bougé, pour ne pas accumuler des points superposés. */
fun Stroke.extend(p: PointF, minDistance: Float) {
    if (tool.isShape && points.size > 1) {
        points[points.lastIndex] = p
        return
    }
    val last = points.lastOrNull()
    if (last == null || abs(last.x - p.x) + abs(last.y - p.y) >= minDistance) points += p
}
