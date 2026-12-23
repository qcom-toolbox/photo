package com.qcomtoolbox.calques.render

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.CornerPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import android.util.SizeF
import com.qcomtoolbox.calques.data.AssetStore
import com.qcomtoolbox.calques.model.Adjust
import com.qcomtoolbox.calques.model.Align
import com.qcomtoolbox.calques.model.Blend
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.model.Shadow
import com.qcomtoolbox.calques.model.ShapeKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Seul endroit où un document est dessiné : l'éditeur, les miniatures et les exports passent
 * tous par ici, donc le fichier exporté est identique à l'écran.
 */
class LayerRenderer(val fonts: FontLibrary) {
    private class TextLayout(val fill: StaticLayout, val outline: StaticLayout?, val padding: Float, val size: SizeF)
    private class ShadowMask(val bitmap: Bitmap, val scale: Float, val offsetX: Float, val offsetY: Float)

    private val textCache = LruCache<Content.Text, TextLayout>(48)
    private val shadowCache = LruCache<Pair<Content, Float>, ShadowMask>(24)

    /** Vide les caches dépendant des polices, après l'import d'une police. */
    fun fontsChanged() {
        textCache.evictAll()
        shadowCache.evictAll()
    }

    fun size(content: Content): SizeF = when (content) {
        is Content.Raster -> SizeF(content.width.toFloat(), content.height.toFloat())
        is Content.Vector -> SizeF(content.width, content.height)
        is Content.Shape -> SizeF(content.width, content.height)
        is Content.Text -> layout(content).size
    }

    /** Matrice du repère du contenu (origine en haut à gauche) vers celui du document. */
    fun matrix(layer: Layer): Matrix {
        val s = size(layer.content)
        val t = layer.transform
        return Matrix().apply {
            postTranslate(-s.width / 2, -s.height / 2)
            postScale(if (t.flipH) -t.scaleX else t.scaleX, if (t.flipV) -t.scaleY else t.scaleY)
            postRotate(t.rotation)
            postTranslate(t.cx, t.cy)
        }
    }

    fun bounds(layer: Layer): RectF {
        val s = size(layer.content)
        return RectF(0f, 0f, s.width, s.height).also { matrix(layer).mapRect(it) }
    }

    /**
     * [override] permet au mode dessin de remplacer le contenu d'un calque en cours de retouche ;
     * il renvoie true s'il a dessiné le contenu lui-même.
     */
    fun drawDocument(canvas: Canvas, doc: Document, store: AssetStore, override: ((Layer, Canvas) -> Boolean)? = null) {
        val save = canvas.saveLayer(0f, 0f, doc.width.toFloat(), doc.height.toFloat(), null)
        canvas.clipRect(0f, 0f, doc.width.toFloat(), doc.height.toFloat())
        doc.background?.let { canvas.drawColor(it) }
        for (layer in doc.layers) if (layer.visible) drawLayer(canvas, layer, store, override)
        canvas.restoreToCount(save)
    }

    fun drawLayer(canvas: Canvas, layer: Layer, store: AssetStore, override: ((Layer, Canvas) -> Boolean)? = null) {
        layer.shadow?.let { drawShadow(canvas, layer, it, store) }
        val s = size(layer.content)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.alpha = (layer.opacity * 255).roundToInt().coerceIn(0, 255)
        if (layer.blend != Blend.NORMAL) paint.blendMode = layer.blend.toAndroid()
        if (!layer.adjust.isIdentity) paint.colorFilter = ColorMatrixColorFilter(layer.adjust.toMatrix())
        val save = canvas.save()
        canvas.concat(matrix(layer))
        val content = layer.content
        val plain = layer.opacity >= 1f && layer.blend == Blend.NORMAL && layer.adjust.isIdentity
        when {
            override != null -> {
                val inner = canvas.saveLayer(0f, 0f, s.width, s.height, paint)
                if (!override(layer, canvas)) drawContent(canvas, content, store)
                canvas.restoreToCount(inner)
            }
            content is Content.Raster -> store.bitmap(content.asset)?.let { canvas.drawBitmap(it, 0f, 0f, paint) }
            plain -> drawContent(canvas, content, store)
            else -> {
                canvas.saveLayer(-1f, -1f, s.width + 1, s.height + 1, paint)
                drawContent(canvas, content, store)
            }
        }
        canvas.restoreToCount(save)
    }

    /** Dessine le contenu brut, sans transformation ni effets. */
    fun drawContent(canvas: Canvas, content: Content, store: AssetStore) {
        when (content) {
            is Content.Raster -> store.bitmap(content.asset)?.let {
                canvas.drawBitmap(it, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            is Content.Vector -> store.vector(content.asset)?.let { svg ->
                val area = RectF(0f, 0f, content.width, content.height)
                val save = if (content.tint != null) {
                    canvas.saveLayer(area, Paint().apply {
                        colorFilter = PorterDuffColorFilter(content.tint, PorterDuff.Mode.SRC_IN)
                    })
                } else {
                    canvas.save()
                }
                synchronized(svg) { svg.renderToCanvas(canvas, area) }
                canvas.restoreToCount(save)
            }
            is Content.Text -> {
                val l = layout(content)
                content.background?.let {
                    val radius = content.size * 0.2f
                    canvas.drawRoundRect(
                        0f, 0f, l.size.width, l.size.height, radius, radius,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it },
                    )
                }
                val save = canvas.save()
                canvas.translate(l.padding, l.padding)
                l.outline?.draw(canvas)
                l.fill.draw(canvas)
                canvas.restoreToCount(save)
            }
            is Content.Shape -> {
                val inset = if (content.stroke != null) content.strokeWidth / 2 else 0f
                val maxInset = min(content.width, content.height) * 0.45f
                val i = min(inset, maxInset)
                val path = shapePath(content.kind, i, i, content.width - i, content.height - i, content.corner)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
                val ownsCorners = content.kind in setOf(ShapeKind.RECTANGLE, ShapeKind.LINE, ShapeKind.ELLIPSE, ShapeKind.BUBBLE)
                if (content.corner > 0 && !ownsCorners) {
                    paint.pathEffect = CornerPathEffect(content.corner * min(content.width, content.height) / 3)
                }
                content.fill?.let {
                    paint.color = it
                    canvas.drawPath(path, paint)
                }
                content.stroke?.let {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = i * 2
                    paint.color = it
                    canvas.drawPath(path, paint)
                }
            }
        }
    }

    fun renderDocument(doc: Document, store: AssetStore, scale: Float = 1f): Bitmap {
        store.load(doc)
        val bitmap = Bitmap.createBitmap(
            (doc.width * scale).roundToInt().coerceAtLeast(1),
            (doc.height * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.scale(bitmap.width / doc.width.toFloat(), bitmap.height / doc.height.toFloat())
        drawDocument(canvas, doc, store)
        return bitmap
    }

    /** Vignette du contenu seul, pour la liste des calques. */
    fun renderThumbnail(layer: Layer, store: AssetStore, side: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val s = size(layer.content)
        val scale = side / max(s.width, s.height)
        val canvas = Canvas(bitmap)
        canvas.translate((side - s.width * scale) / 2, (side - s.height * scale) / 2)
        canvas.scale(scale, scale)
        if (!layer.adjust.isIdentity) {
            canvas.saveLayer(null, Paint().apply { colorFilter = ColorMatrixColorFilter(layer.adjust.toMatrix()) })
        }
        drawContent(canvas, layer.content, store)
        return bitmap
    }

    // --- Ombre -------------------------------------------------------------------------------

    fun drawShadow(canvas: Canvas, layer: Layer, shadow: Shadow, store: AssetStore) {
        val mask = shadowMask(layer.content, shadow.blur, store) ?: return
        val offset = shadowOffset(layer, shadow)
        val save = canvas.save()
        canvas.translate(offset.first, offset.second)
        canvas.concat(matrix(layer))
        canvas.scale(1 / mask.scale, 1 / mask.scale)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        paint.color = shadow.color
        paint.alpha = (shadow.opacity * layer.opacity * 255).roundToInt().coerceIn(0, 255)
        canvas.drawBitmap(mask.bitmap, mask.offsetX, mask.offsetY, paint)
        canvas.restoreToCount(save)
    }

    fun shadowBounds(layer: Layer, shadow: Shadow): RectF {
        val s = size(layer.content)
        val spread = max(s.width, s.height) * shadow.blur * 3 + 4
        val rect = RectF(-spread, -spread, s.width + spread, s.height + spread)
        matrix(layer).mapRect(rect)
        val offset = shadowOffset(layer, shadow)
        rect.offset(offset.first, offset.second)
        return rect
    }

    private fun shadowOffset(layer: Layer, shadow: Shadow): Pair<Float, Float> {
        val s = size(layer.content)
        val reach = shadow.distance * max(s.width * layer.transform.scaleX, s.height * layer.transform.scaleY)
        val a = shadow.angle * PI.toFloat() / 180
        return cos(a) * reach to sin(a) * reach
    }

    private fun shadowMask(content: Content, blur: Float, store: AssetStore): ShadowMask? {
        if (content is Content.Raster && store.bitmap(content.asset) == null) return null
        if (content is Content.Vector && store.vector(content.asset) == null) return null
        val step = (blur * 200).roundToInt() / 200f
        val key = content to step
        shadowCache.get(key)?.let { return it }
        val s = size(content)
        val longest = max(s.width, s.height)
        // Une ombre floue n'a pas besoin de détails : 1024 px suffisent.
        val scale = min(1f, 1024f / longest)
        val radius = step * longest * scale
        val margin = 2f
        val source = Bitmap.createBitmap(
            ceil(s.width * scale + margin * 2).toInt(), ceil(s.height * scale + margin * 2).toInt(), Bitmap.Config.ARGB_8888,
        )
        Canvas(source).apply {
            translate(margin, margin)
            scale(scale, scale)
            drawContent(this, content, store)
        }
        val offset = IntArray(2)
        val paint = Paint().apply { if (radius > 0.5f) maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) }
        val alpha = source.extractAlpha(paint, offset)
        source.recycle()
        return ShadowMask(alpha, scale, offset[0] - margin, offset[1] - margin).also { shadowCache.put(key, it) }
    }

    // --- Texte -------------------------------------------------------------------------------

    private fun layout(content: Content.Text): TextLayout {
        textCache.get(content)?.let { return it }
        val text = content.text.ifEmpty { " " }
        fun paint() = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = fonts.typeface(content.font)
            textSize = content.size
            color = content.color
            letterSpacing = content.letterSpacing
            isFakeBoldText = content.bold
            textSkewX = if (content.italic) -0.25f else 0f
            isLinearText = true
        }
        val fillPaint = paint()
        val width = ceil(Layout.getDesiredWidth(text, fillPaint)).toInt().coerceAtLeast(1)
        fun build(p: TextPaint) = StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(
                when (content.align) {
                    Align.LEFT -> Layout.Alignment.ALIGN_NORMAL
                    Align.CENTER -> Layout.Alignment.ALIGN_CENTER
                    Align.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                },
            )
            .setLineSpacing(0f, content.lineSpacing)
            .setIncludePad(true)
            .build()

        val outline = if (content.outline > 0) {
            build(paint().apply {
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeWidth = content.outline * content.size
                color = content.outlineColor
            })
        } else {
            null
        }
        val fill = build(fillPaint)
        val padding = content.size * (0.12f + content.outline / 2 + if (content.background != null) 0.15f else 0f)
        val size = SizeF(width + padding * 2, fill.height + padding * 2)
        return TextLayout(fill, outline, padding, size).also { textCache.put(content, it) }
    }
}

fun Blend.toAndroid(): BlendMode = when (this) {
    Blend.NORMAL -> BlendMode.SRC_OVER
    Blend.MULTIPLY -> BlendMode.MULTIPLY
    Blend.SCREEN -> BlendMode.SCREEN
    Blend.OVERLAY -> BlendMode.OVERLAY
    Blend.DARKEN -> BlendMode.DARKEN
    Blend.LIGHTEN -> BlendMode.LIGHTEN
    Blend.COLOR_DODGE -> BlendMode.COLOR_DODGE
    Blend.COLOR_BURN -> BlendMode.COLOR_BURN
    Blend.HARD_LIGHT -> BlendMode.HARD_LIGHT
    Blend.SOFT_LIGHT -> BlendMode.SOFT_LIGHT
    Blend.DIFFERENCE -> BlendMode.DIFFERENCE
    Blend.EXCLUSION -> BlendMode.EXCLUSION
    Blend.ADD -> BlendMode.PLUS
    Blend.HUE -> BlendMode.HUE
    Blend.SATURATION -> BlendMode.SATURATION
    Blend.COLOR -> BlendMode.COLOR
    Blend.LUMINOSITY -> BlendMode.LUMINOSITY
}

/** Tous les réglages vont de -1 à 1, 0 étant neutre. */
fun Adjust.toMatrix(): ColorMatrix {
    val m = ColorMatrix()
    if (hue != 0f) {
        // Rotation autour de l'axe des gris, en conservant la luminance.
        val a = hue * PI.toFloat()
        val c = cos(a)
        val s = sin(a)
        val lr = 0.213f
        val lg = 0.715f
        val lb = 0.072f
        m.postConcat(
            ColorMatrix(
                floatArrayOf(
                    lr + c * (1 - lr) - s * lr, lg - c * lg - s * lg, lb - c * lb + s * (1 - lb), 0f, 0f,
                    lr - c * lr + s * 0.143f, lg + c * (1 - lg) + s * 0.140f, lb - c * lb - s * 0.283f, 0f, 0f,
                    lr - c * lr - s * (1 - lr), lg - c * lg + s * lg, lb + c * (1 - lb) + s * lb, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
    }
    if (saturation != 0f) m.postConcat(ColorMatrix().apply { setSaturation(1 + saturation) })
    if (contrast != 0f || brightness != 0f || temperature != 0f) {
        val k = if (contrast >= 0) 1 + contrast * 1.5f else 1 + contrast * 0.9f
        val o = 127.5f * (1 - k) + brightness * 127.5f
        val t = temperature * 40
        m.postConcat(
            ColorMatrix(
                floatArrayOf(
                    k, 0f, 0f, 0f, o + t,
                    0f, k, 0f, 0f, o + abs(t) * 0.1f,
                    0f, 0f, k, 0f, o - t,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
    }
    return m
}
