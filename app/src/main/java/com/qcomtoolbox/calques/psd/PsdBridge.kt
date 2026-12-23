package com.qcomtoolbox.calques.psd

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import com.qcomtoolbox.calques.data.AppJson
import com.qcomtoolbox.calques.data.AssetStore
import com.qcomtoolbox.calques.data.MAX_BITMAP_SIDE
import com.qcomtoolbox.calques.model.Adjust
import com.qcomtoolbox.calques.model.Blend
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.model.Transform
import com.qcomtoolbox.calques.render.LayerRenderer
import kotlinx.serialization.Serializable
import java.io.File
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Données propres à Calques glissées dans le PSD. Photoshop voit des calques de pixels ; Calques
 * retrouve ses textes, formes et SVG modifiables, sauf si leurs pixels ont été retouchés ailleurs.
 */
@Serializable
private data class PsdMetadata(val background: Int? = null, val entries: List<Entry> = emptyList()) {
    @Serializable
    data class Entry(
        val index: Int,
        val crc: Long,
        val left: Int,
        val top: Int,
        /** Calque modifiable d'origine, absent pour une ombre ou pour la couleur de fond. */
        val layer: Layer? = null,
        val svg: String? = null,
        /** Index du calque auquel appartient cette ombre. */
        val shadowOf: Int? = null,
        val isBackground: Boolean = false,
    )
}

class PsdBridge(private val renderer: LayerRenderer, private val cacheDir: File) {

    fun export(doc: Document, store: AssetStore, output: OutputStream) {
        store.load(doc)
        val sources = mutableListOf<PsdLayerSource>()
        val drafts = mutableListOf<PsdMetadata.Entry>()
        fun add(entry: PsdMetadata.Entry?, source: PsdLayerSource) {
            entry?.let { drafts += it.copy(index = sources.size) }
            sources += source
        }

        doc.background?.let { color ->
            add(
                PsdMetadata.Entry(0, 0, 0, 0, isBackground = true),
                PsdLayerSource("Fond", 1f, true, Blend.NORMAL) {
                    PsdImage(0, 0, bitmap(Rect(0, 0, doc.width, doc.height)) { it.drawColor(color) })
                },
            )
        }
        for (layer in doc.layers) {
            layer.shadow?.let { shadow ->
                val solid = layer.copy(opacity = 1f)
                val area = area(renderer.shadowBounds(layer, shadow), doc)
                add(
                    PsdMetadata.Entry(0, 0, 0, 0, shadowOf = sources.size + 1),
                    PsdLayerSource("Ombre – ${layer.name}", layer.opacity, layer.visible, Blend.NORMAL) {
                        PsdImage(area.left, area.top, bitmap(area) { renderer.drawShadow(it, solid, shadow, store) })
                    },
                )
            }
            val area = area(renderer.bounds(layer), doc)
            val flat = layer.copy(opacity = 1f, blend = Blend.NORMAL, shadow = null)
            val content = layer.content
            val entry = if (content is Content.Raster) null else {
                val svg = (content as? Content.Vector)?.let { store.file(it.asset).readText() }
                PsdMetadata.Entry(0, 0, 0, 0, layer = layer, svg = svg)
            }
            add(
                entry,
                PsdLayerSource(layer.name, layer.opacity, layer.visible, layer.blend) {
                    PsdImage(area.left, area.top, bitmap(area) { renderer.drawLayer(it, flat, store) })
                },
            )
        }

        PsdWriter(File.createTempFile("psd", ".tmp", cacheDir)).write(
            output, doc.width, doc.height, sources,
            composite = { renderer.renderDocument(doc, store) },
            metadata = { written ->
                val entries = drafts.map {
                    val w = written[it.index]
                    it.copy(crc = w.crc, left = w.left, top = w.top)
                }
                AppJson.encodeToString(PsdMetadata.serializer(), PsdMetadata(doc.background, entries)).toByteArray()
            },
        )
    }

    fun import(file: File, store: AssetStore): Document {
        var info = PsdInfo(1, 1, null)
        var meta = PsdMetadata()
        class Item(val psd: PsdLayer, val layer: Layer, val entry: PsdMetadata.Entry?)

        val items = mutableListOf<Item>()
        PsdReader(file).use { reader ->
            reader.read(
                onStart = {
                    info = it
                    meta = it.metadata?.let { bytes ->
                        runCatching { AppJson.decodeFromString<PsdMetadata>(String(bytes)) }.getOrNull()
                    } ?: PsdMetadata()
                },
                onLayer = { psd ->
                    // Les index bougent si l'on réorganise les calques ailleurs : seule l'empreinte compte.
                    val entry = meta.entries.firstOrNull { e -> e.crc == psd.crc && items.none { it.entry == e } }
                    val restored = entry?.layer?.let { restore(it, entry, psd, store) }
                    items += Item(psd, restored ?: raster(psd, store), entry)
                },
            )
        }

        fun offset(i: Item) = i.entry?.let { (i.psd.left - it.left) to (i.psd.top - it.top) }
        val background = items.firstOrNull()?.takeIf {
            it.entry?.isBackground == true && it.psd.visible && it.psd.opacity == 1f && offset(it) == (0 to 0)
        }
        val shadows = mutableMapOf<Item, Item>()
        items.zipWithNext { below, above ->
            val attached = below.entry?.shadowOf != null && below.entry.shadowOf == above.entry?.index &&
                offset(below) == offset(above) && below.psd.visible == above.psd.visible && below.psd.opacity == above.psd.opacity
            if (attached) shadows[above] = below
        }
        val layers = items.filter { it !== background && it !in shadows.values }.map {
            if (it in shadows) it.layer else it.layer.copy(shadow = null)
        }
        // Seuls les fichiers réellement utilisés doivent rester sur le disque.
        val doc = Document(info.width, info.height, if (background != null) meta.background else null, layers)
        store.collectGarbage(doc)
        store.trim(doc.assets())
        return doc
    }

    private fun restore(saved: Layer, entry: PsdMetadata.Entry, psd: PsdLayer, store: AssetStore): Layer? {
        val content = when (val c = saved.content) {
            is Content.Vector -> {
                val svg = entry.svg ?: return null
                val imported = runCatching { store.importSvg(svg.toByteArray()) }.getOrNull() ?: return null
                c.copy(asset = imported.asset)
            }
            is Content.Raster -> return null
            else -> c
        }
        val t = saved.transform
        return saved.copy(
            id = com.qcomtoolbox.calques.model.newId(),
            name = psd.name,
            content = content,
            opacity = psd.opacity,
            visible = psd.visible,
            blend = psd.blend,
            transform = t.copy(cx = t.cx + psd.left - entry.left, cy = t.cy + psd.top - entry.top),
        )
    }

    private fun raster(psd: PsdLayer, store: AssetStore): Layer {
        val source = psd.bitmap
        val longest = max(source.width, source.height)
        val bitmap = if (longest > MAX_BITMAP_SIDE) {
            val k = MAX_BITMAP_SIDE.toFloat() / longest
            Bitmap.createScaledBitmap(
                source, (source.width * k).roundToInt().coerceAtLeast(1), (source.height * k).roundToInt().coerceAtLeast(1), true,
            )
        } else {
            source
        }
        return Layer(
            name = psd.name.ifBlank { "Calque ${psd.index + 1}" },
            content = store.put(bitmap),
            transform = Transform(
                cx = psd.left + source.width / 2f,
                cy = psd.top + source.height / 2f,
                scaleX = source.width / bitmap.width.toFloat(),
                scaleY = source.height / bitmap.height.toFloat(),
            ),
            visible = psd.visible,
            opacity = psd.opacity,
            blend = psd.blend,
            adjust = Adjust(),
        )
    }

    /** Zone entière couverte, débords compris, mais jamais à plus d'une page autour du document. */
    private fun area(bounds: RectF, doc: Document): Rect {
        val r = Rect()
        bounds.roundOut(r)
        r.inset(-1, -1)
        if (!r.intersect(-doc.width, -doc.height, doc.width * 2, doc.height * 2)) return Rect(0, 0, 1, 1)
        return r
    }

    private fun bitmap(area: Rect, draw: (Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(-area.left.toFloat(), -area.top.toFloat())
        draw(canvas)
        return bitmap
    }
}
