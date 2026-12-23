package com.qcomtoolbox.calques.render

import android.graphics.Path
import com.qcomtoolbox.calques.model.ShapeKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Tracé de [kind] dans le rectangle donné. */
fun shapePath(kind: ShapeKind, l: Float, t: Float, r: Float, b: Float, corner: Float): Path {
    val path = Path()
    val w = r - l
    val h = b - t
    fun x(f: Float) = l + w * f
    fun y(f: Float) = t + h * f
    fun polygon(vararg p: Float) {
        path.moveTo(x(p[0]), y(p[1]))
        for (i in 2 until p.size step 2) path.lineTo(x(p[i]), y(p[i + 1]))
        path.close()
    }
    /** Points répartis sur un cercle, étirés pour toucher les quatre bords. */
    fun radial(count: Int, inner: Float) {
        val pts = List(count) { i ->
            val a = -PI / 2 + 2 * PI * i / count
            val k = if (i % 2 == 1) inner else 1f
            (cos(a) * k).toFloat() to (sin(a) * k).toFloat()
        }
        val minX = pts.minOf { it.first }
        val maxX = pts.maxOf { it.first }
        val minY = pts.minOf { it.second }
        val maxY = pts.maxOf { it.second }
        polygon(*pts.flatMap { listOf((it.first - minX) / (maxX - minX), (it.second - minY) / (maxY - minY)) }.toFloatArray())
    }
    when (kind) {
        ShapeKind.RECTANGLE, ShapeKind.LINE -> {
            val radius = corner * min(w, h) / 2
            path.addRoundRect(l, t, r, b, radius, radius, Path.Direction.CW)
        }
        ShapeKind.ELLIPSE -> path.addOval(l, t, r, b, Path.Direction.CW)
        ShapeKind.TRIANGLE -> polygon(.5f, 0f, 1f, 1f, 0f, 1f)
        ShapeKind.STAR -> radial(10, 0.45f)
        ShapeKind.HEXAGON -> radial(6, 1f)
        ShapeKind.ARROW -> polygon(0f, .3f, .6f, .3f, .6f, 0f, 1f, .5f, .6f, 1f, .6f, .7f, 0f, .7f)
        ShapeKind.HEART -> {
            path.moveTo(x(.5f), y(1f))
            path.cubicTo(x(-.25f), y(.5f), x(.05f), y(-.1f), x(.5f), y(.2f))
            path.cubicTo(x(.95f), y(-.1f), x(1.25f), y(.5f), x(.5f), y(1f))
            path.close()
        }
        ShapeKind.BUBBLE -> {
            val radius = (0.3f + corner * 0.7f) * min(w, h * 0.8f) / 2
            path.addRoundRect(l, t, r, y(.8f), radius, radius, Path.Direction.CW)
            val tail = Path().apply {
                moveTo(x(.2f), y(.75f)); lineTo(x(.2f), y(1f)); lineTo(x(.45f), y(.75f)); close()
            }
            path.op(tail, Path.Op.UNION)
        }
    }
    return path
}
