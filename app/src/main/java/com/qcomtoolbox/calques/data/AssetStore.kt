package com.qcomtoolbox.calques.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.caverock.androidsvg.SVG
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.model.newId
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Côté maximal d'un bitmap : au-delà, le GPU de nombreux téléphones refuse de l'afficher. */
const val MAX_BITMAP_SIDE = 4096

/** Images d'un projet : un fichier par image, jamais modifié après écriture. */
class AssetStore(private val dir: File) {
    private val bitmaps = ConcurrentHashMap<String, Bitmap>()
    private val vectors = ConcurrentHashMap<String, SVG>()

    init {
        dir.mkdirs()
    }

    fun file(name: String) = File(dir, name)

    /** Image déjà en mémoire, ou null tant que [load] n'a pas été appelé. */
    fun bitmap(name: String): Bitmap? = bitmaps[name]
    fun vector(name: String): SVG? = vectors[name]

    fun requireBitmap(raster: Content.Raster): Bitmap =
        requireBitmap(raster.asset, raster.width, raster.height)

    fun requireBitmap(name: String, width: Int, height: Int): Bitmap =
        bitmaps[name] ?: decode(source(file(name)), width, height).also { bitmaps[name] = it }

    /** Charge tout ce qu'il faut pour afficher [doc]. À appeler hors du thread principal. */
    fun load(doc: Document) {
        for (layer in doc.layers) when (val c = layer.content) {
            is Content.Raster -> requireBitmap(c)
            is Content.Vector -> vectors.getOrPut(c.asset) { parseSvg(file(c.asset).readBytes()) }
            else -> Unit
        }
    }

    /** Oublie les images qui ne servent plus à l'affichage ; elles restent sur le disque. */
    fun trim(keep: Set<String>) {
        bitmaps.keys.retainAll { it in keep }
        vectors.keys.retainAll { it in keep }
    }

    /** Supprime les fichiers orphelins laissés par l'historique d'annulation. */
    fun collectGarbage(doc: Document) {
        val used = doc.assets()
        dir.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    fun put(bitmap: Bitmap): Content.Raster {
        val name = newId() + ".png"
        writeAtomically(file(name)) { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        bitmaps[name] = bitmap
        return Content.Raster(name, bitmap.width, bitmap.height)
    }

    /** Copie l'image d'origine telle quelle, sans la recompresser. */
    fun importImage(resolver: ContentResolver, uri: Uri, maxSide: Int): Content.Raster {
        val name = newId() + ".img"
        val target = file(name)
        try {
            (resolver.openInputStream(uri) ?: throw IOException("Image illisible")).use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
            var w = 0
            var h = 0
            val bitmap = ImageDecoder.decodeBitmap(source(target)) { decoder, info, _ ->
                val scale = minOf(1f, maxSide.toFloat() / max(info.size.width, info.size.height))
                w = (info.size.width * scale).roundToInt().coerceAtLeast(1)
                h = (info.size.height * scale).roundToInt().coerceAtLeast(1)
                configure(decoder, w, h)
            }
            bitmaps[name] = bitmap
            return Content.Raster(name, bitmap.width, bitmap.height)
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
    }

    fun importSvg(bytes: ByteArray): Content.Vector {
        val data = if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
        } else {
            bytes
        }
        val svg = parseSvg(data)
        val name = newId() + ".svg"
        writeAtomically(file(name)) { it.write(data) }
        vectors[name] = svg
        return Content.Vector(name, svg.documentViewBox.width(), svg.documentViewBox.height())
    }

    private fun source(file: File) = ImageDecoder.createSource(file)

    private fun decode(source: ImageDecoder.Source, width: Int, height: Int): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, _, _ -> configure(decoder, width, height) }

    private fun configure(decoder: ImageDecoder, width: Int, height: Int) {
        // Un bitmap logiciel est lisible pixel par pixel et dessinable sur un canvas d'export.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        decoder.setTargetSize(width, height)
    }

    companion object {
        /** Garantit une viewBox et une taille de 100 % pour que le dessin remplisse la zone demandée. */
        fun parseSvg(data: ByteArray): SVG {
            val svg = SVG.getFromInputStream(ByteArrayInputStream(data))
            if (svg.documentViewBox == null) {
                val w = svg.documentWidth.takeIf { it > 0 } ?: 512f
                val h = svg.documentHeight.takeIf { it > 0 } ?: 512f
                svg.setDocumentViewBox(0f, 0f, w, h)
            }
            if (svg.documentViewBox.width() <= 0 || svg.documentViewBox.height() <= 0) throw IOException("SVG vide")
            svg.setDocumentWidth("100%")
            svg.setDocumentHeight("100%")
            return svg
        }
    }
}

fun writeAtomically(file: File, block: (java.io.OutputStream) -> Unit) {
    val tmp = File(file.parentFile, file.name + ".tmp")
    tmp.outputStream().buffered().use(block)
    if (!tmp.renameTo(file)) throw IOException("Écriture impossible : ${file.name}")
}
