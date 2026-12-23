package com.qcomtoolbox.calques.psd

import android.graphics.Bitmap
import com.qcomtoolbox.calques.model.Blend
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.util.zip.Inflater

class PsdLayer(
    val index: Int,
    val name: String,
    val left: Int,
    val top: Int,
    val opacity: Float,
    val visible: Boolean,
    val blend: Blend,
    /** Empreinte des pixels d'origine, avant application des masques. */
    val crc: Long,
    val bitmap: Bitmap,
)

class PsdInfo(val width: Int, val height: Int, val metadata: ByteArray?)

/**
 * Lit les PSD et PSB : RVB, niveaux de gris et CMJN, en 8 ou 16 bits. Groupes, masques de fusion
 * et masques d'écrêtage sont aplatis dans chaque calque. Sans calque, l'image fusionnée est rendue.
 */
class PsdReader(file: File) : AutoCloseable {
    private val raf = RandomAccessFile(file, "r")
    private val buf: ByteBuffer

    private var big = false
    private var channels = 0
    private var width = 0
    private var height = 0
    private var depth = 8
    private var mode = 3

    init {
        try {
            if (raf.length() < 26 || raf.length() > Int.MAX_VALUE) throw IOException("Fichier PSD invalide ou trop gros")
            buf = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
        } catch (e: Throwable) {
            raf.close()
            throw e
        }
    }

    override fun close() = raf.close()

    private class Channel(val id: Int, val length: Long)
    private class Mask(val top: Int, val left: Int, val bottom: Int, val right: Int, val default: Int, val enabled: Boolean)
    private class Record(
        val top: Int, val left: Int, val bottom: Int, val right: Int, val channels: List<Channel>, val blend: String,
        val opacity: Int, val clipped: Boolean, val hidden: Boolean, val mask: Mask?, val name: String, val section: Int,
        val fill: Int,
    ) {
        var data = 0
        var groupOpacity = 1f
        var groupVisible = true
        val width get() = right - left
        val height get() = bottom - top
    }

    /** [onLayer] reçoit les calques du bas vers le haut, un par un pour ne pas tout garder en mémoire. */
    fun read(onStart: (PsdInfo) -> Unit, onLayer: (PsdLayer) -> Unit) {
        try {
            readUnchecked(onStart, onLayer)
        } catch (e: java.nio.BufferUnderflowException) {
            throw IOException("Fichier PSD tronqué", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("Fichier PSD corrompu", e)
        } catch (e: IndexOutOfBoundsException) {
            throw IOException("Fichier PSD corrompu", e)
        }
    }

    private fun readUnchecked(onStart: (PsdInfo) -> Unit, onLayer: (PsdLayer) -> Unit) {
        if (ascii(4) != "8BPS") throw IOException("Ce fichier n'est pas un PSD")
        big = when (buf.short.toInt()) {
            1 -> false
            2 -> true
            else -> throw IOException("Version de PSD inconnue")
        }
        skip(6)
        channels = buf.short.toInt()
        height = buf.int
        width = buf.int
        depth = buf.short.toInt()
        mode = buf.short.toInt()
        if (width !in 1..30000 || height !in 1..30000) throw IOException("Dimensions de PSD non prises en charge")
        if (depth != 8 && depth != 16) throw IOException("PSD $depth bits non pris en charge (8 ou 16 bits uniquement)")
        if (mode !in listOf(1, 3, 4)) throw IOException("Mode couleur du PSD non pris en charge (RVB, gris ou CMJN uniquement)")
        skip(buf.int)

        val resourcesEnd = buf.int.let { buf.position() + it }
        onStart(PsdInfo(width, height, readMetadata(resourcesEnd)))
        buf.position(resourcesEnd)

        val sectionLength = length()
        val sectionEnd = buf.position() + sectionLength.toInt()
        val records = if (sectionLength > 0) readLayerSection(sectionEnd) else emptyList()
        if (!emitLayers(records, onLayer)) {
            buf.position(sectionEnd)
            onLayer(readComposite())
        }
    }

    private fun readMetadata(end: Int): ByteArray? {
        while (buf.position() + 12 <= end) {
            if (ascii(4) != "8BIM") return null
            val id = buf.short.toInt()
            val nameLength = buf.get().toInt() and 0xFF
            skip(nameLength + (nameLength + 1) % 2)
            val size = buf.int
            if (id == CALQUES_RESOURCE_ID) return bytes(size)
            skip(size + size % 2)
        }
        return null
    }

    private fun readLayerSection(end: Int): List<Record> {
        val infoLength = length().toInt()
        val infoEnd = buf.position() + infoLength
        if (infoLength > 0) return readRecords()
        // En 16 bits, les calques sont rangés dans un bloc supplémentaire « Lr16 ».
        buf.position(infoEnd)
        if (buf.position() + 4 > end) return emptyList()
        skip(buf.int)
        while (buf.position() + 12 <= end) {
            if (ascii(4) !in SIGNATURES) return emptyList()
            val key = ascii(4)
            val size = if (big && key in LONG_KEYS) buf.long.toInt() else buf.int
            val next = buf.position() + (size + 3) / 4 * 4
            if (key == "Lr16" && size > 0) return readRecords()
            buf.position(minOf(next, end))
        }
        return emptyList()
    }

    private fun readRecords(): List<Record> {
        val count = kotlin.math.abs(buf.short.toInt())
        val records = List(count) { readRecord() }
        var offset = buf.position()
        for (r in records) {
            r.data = offset
            offset += r.channels.sumOf { it.length }.toInt()
        }
        // Les groupes se lisent du haut vers le bas : en-tête, contenu, puis séparateur.
        val groups = ArrayDeque<Pair<Boolean, Float>>()
        for (r in records.asReversed()) {
            when (r.section) {
                1, 2 -> {
                    val parent = groups.lastOrNull() ?: (true to 1f)
                    groups.addLast((parent.first && !r.hidden) to parent.second * r.opacity / 255f * r.fill / 255f)
                }
                3 -> groups.removeLastOrNull()
                else -> groups.lastOrNull()?.let {
                    r.groupVisible = it.first
                    r.groupOpacity = it.second
                }
            }
        }
        return records
    }

    private fun readRecord(): Record {
        val top = buf.int
        val left = buf.int
        val bottom = buf.int
        val right = buf.int
        val channelList = List(buf.short.toInt()) { Channel(buf.short.toInt(), length()) }
        ascii(4)
        val blend = ascii(4)
        val opacity = buf.get().toInt() and 0xFF
        val clipped = buf.get().toInt() != 0
        val flags = buf.get().toInt()
        skip(1)
        val extraEnd = buf.int.let { buf.position() + it }

        val maskSize = buf.int
        val maskEnd = buf.position() + maskSize
        val mask = if (maskSize >= 18) {
            val t = buf.int
            val l = buf.int
            val b = buf.int
            val r = buf.int
            val default = buf.get().toInt() and 0xFF
            Mask(t, l, b, r, default, buf.get().toInt() and 2 == 0)
        } else {
            null
        }
        buf.position(maskEnd)
        skip(buf.int)
        val nameLength = buf.get().toInt() and 0xFF
        var name = String(bytes(nameLength), MAC_ROMAN)
        skip((4 - (nameLength + 1) % 4) % 4)

        var section = 0
        var fill = 255
        while (buf.position() + 12 <= extraEnd) {
            if (ascii(4) !in SIGNATURES) break
            val key = ascii(4)
            val size = if (big && key in LONG_KEYS) buf.long.toInt() else buf.int
            val next = buf.position() + size + size % 2
            when (key) {
                "luni" -> {
                    val n = buf.int.coerceIn(0, (size - 4) / 2)
                    name = String(CharArray(n) { buf.char }).trimEnd('\u0000')
                }
                "lsct", "lsdk" -> section = buf.int
                "iOpa" -> fill = buf.get().toInt() and 0xFF
            }
            buf.position(minOf(next, extraEnd))
        }
        buf.position(extraEnd)
        return Record(top, left, bottom, right, channelList, blend, opacity, clipped, flags and 2 != 0, mask, name, section, fill)
    }

    private fun emitLayers(records: List<Record>, onLayer: (PsdLayer) -> Unit): Boolean {
        var emitted = false
        var base: ClipBase? = null
        records.forEachIndexed { index, r ->
            if (r.section != 0) {
                base = null
                return@forEachIndexed
            }
            val w = r.width
            val h = r.height
            // Calque vide, ou calque de réglage sans pixels.
            if (w <= 0 || h <= 0 || r.channels.none { it.id >= 0 }) return@forEachIndexed
            if (w.toLong() * h > MAX_PIXELS) throw IOException("Le calque « ${r.name} » est trop grand")

            val planes = arrayOfNulls<ByteArray>(5)
            var maskPlane: ByteArray? = null
            var offset = r.data
            for (c in r.channels) {
                when {
                    c.id in 0..3 -> planes[c.id] = readChannel(offset, c.length.toInt(), w, h)
                    c.id == -1 -> planes[4] = readChannel(offset, c.length.toInt(), w, h)
                    c.id == -2 && r.mask != null && r.mask.enabled -> {
                        val m = r.mask
                        if (m.right > m.left && m.bottom > m.top) {
                            maskPlane = readChannel(offset, c.length.toInt(), m.right - m.left, m.bottom - m.top)
                        }
                    }
                }
                offset += c.length.toInt()
            }
            val argb = toArgb(planes, w * h)
            val crc = pixelCrc(argb)
            if (r.mask != null && r.mask.enabled) {
                val m = r.mask
                multiplyAlpha(argb, r) { x, y ->
                    val inside = maskPlane != null && x >= m.left && x < m.right && y >= m.top && y < m.bottom
                    if (inside) maskPlane[(y - m.top) * (m.right - m.left) + x - m.left].toInt() and 0xFF else m.default
                }
            }
            val clip = base
            if (!r.clipped) {
                base = if (records.getOrNull(index + 1)?.clipped == true) ClipBase(r, argb) else null
            } else if (clip != null) {
                multiplyAlpha(argb, r, clip::alphaAt)
            }
            onLayer(
                PsdLayer(
                    index = index,
                    name = r.name,
                    left = r.left,
                    top = r.top,
                    opacity = r.opacity / 255f * r.fill / 255f * r.groupOpacity,
                    visible = !r.hidden && r.groupVisible,
                    blend = Blend.fromPsd(r.blend),
                    crc = crc,
                    bitmap = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888),
                ),
            )
            emitted = true
        }
        return emitted
    }

    private class ClipBase(val r: Record, argb: IntArray) {
        private val alpha = ByteArray(argb.size) { (argb[it] ushr 24).toByte() }
        fun alphaAt(x: Int, y: Int): Int {
            val lx = x - r.left
            val ly = y - r.top
            return if (lx < 0 || ly < 0 || lx >= r.width || ly >= r.height) 0 else alpha[ly * r.width + lx].toInt() and 0xFF
        }
    }

    private inline fun multiplyAlpha(argb: IntArray, r: Record, factor: (Int, Int) -> Int) {
        var i = 0
        for (y in r.top until r.bottom) for (x in r.left until r.right) {
            val p = argb[i]
            val a = (p ushr 24) * factor(x, y) / 255
            argb[i++] = (a shl 24) or (p and 0xFFFFFF)
        }
    }

    private fun toArgb(planes: Array<ByteArray?>, count: Int): IntArray {
        fun v(plane: ByteArray?, i: Int, default: Int) = if (plane == null) default else plane[i].toInt() and 0xFF
        val alpha = planes[4]
        return IntArray(count) { i ->
            val a = v(alpha, i, 255)
            val r: Int
            val g: Int
            val b: Int
            when (mode) {
                1 -> {
                    r = v(planes[0], i, 0)
                    g = r
                    b = r
                }
                4 -> {
                    // Les encres sont stockées inversées : 255 = pas d'encre.
                    val k = v(planes[3], i, 255)
                    r = v(planes[0], i, 255) * k / 255
                    g = v(planes[1], i, 255) * k / 255
                    b = v(planes[2], i, 255) * k / 255
                }
                else -> {
                    r = v(planes[0], i, 0)
                    g = v(planes[1], i, 0)
                    b = v(planes[2], i, 0)
                }
            }
            (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun readChannel(offset: Int, length: Int, w: Int, h: Int): ByteArray {
        if (length < 2) return ByteArray(w * h)
        buf.position(offset)
        val compression = buf.short.toInt()
        val rowBytes = w * depth / 8
        val raw = when (compression) {
            0 -> bytes(rowBytes * h)
            1 -> readRle(h, rowBytes, IntArray(h) { if (big) buf.int else buf.short.toInt() and 0xFFFF })
            2, 3 -> inflate(bytes(length - 2), rowBytes * h).also { if (compression == 3) undoPrediction(it, w, h) }
            else -> throw IOException("Compression PSD inconnue")
        }
        return toEightBits(raw)
    }

    private fun readRle(rows: Int, rowBytes: Int, counts: IntArray): ByteArray {
        val out = ByteArray(rows * rowBytes)
        val packed = bytes(counts.sum())
        var at = 0
        for (y in 0 until rows) {
            PackBits.decode(packed, at, at + counts[y], out, y * rowBytes, rowBytes)
            at += counts[y]
        }
        return out
    }

    private fun inflate(data: ByteArray, size: Int): ByteArray {
        val out = ByteArray(size)
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            var n = 0
            while (n < size) {
                val read = inflater.inflate(out, n, size - n)
                if (read == 0 && (inflater.finished() || inflater.needsInput() || inflater.needsDictionary())) break
                n += read
            }
        } catch (e: java.util.zip.DataFormatException) {
            throw IOException("Données PSD corrompues", e)
        } finally {
            inflater.end()
        }
        return out
    }

    private fun undoPrediction(d: ByteArray, w: Int, h: Int) {
        for (y in 0 until h) {
            if (depth == 8) {
                val s = y * w
                for (x in 1 until w) d[s + x] = (d[s + x] + d[s + x - 1]).toByte()
            } else {
                val s = y * w * 2
                var previous = ((d[s].toInt() and 0xFF) shl 8) or (d[s + 1].toInt() and 0xFF)
                for (x in 1 until w) {
                    val i = s + x * 2
                    previous = (previous + (((d[i].toInt() and 0xFF) shl 8) or (d[i + 1].toInt() and 0xFF))) and 0xFFFF
                    d[i] = (previous ushr 8).toByte()
                    d[i + 1] = previous.toByte()
                }
            }
        }
    }

    private fun toEightBits(d: ByteArray) = if (depth == 8) d else ByteArray(d.size / 2) { d[it * 2] }

    private fun readComposite(): PsdLayer {
        if (width.toLong() * height > MAX_PIXELS) throw IOException("Image trop grande")
        val compression = buf.short.toInt()
        val rowBytes = width * depth / 8
        val colors = when (mode) {
            1 -> 1
            4 -> 4
            else -> 3
        }
        val planes = arrayOfNulls<ByteArray>(5)
        val slots = List(minOf(channels, colors + 1)) { if (it == colors) 4 else it }
        when (compression) {
            0 -> slots.forEach { planes[it] = toEightBits(bytes(rowBytes * height)) }
            1 -> {
                val counts = IntArray(height * channels) { if (big) buf.int else buf.short.toInt() and 0xFFFF }
                slots.forEachIndexed { c, slot ->
                    planes[slot] = toEightBits(readRle(height, rowBytes, counts.copyOfRange(c * height, (c + 1) * height)))
                }
            }
            else -> throw IOException("Compression PSD inconnue")
        }
        val argb = toArgb(planes, width * height)
        val bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
        return PsdLayer(0, "Image", 0, 0, 1f, true, Blend.NORMAL, pixelCrc(argb), bitmap)
    }

    private fun length(): Long = if (big) buf.long else buf.int.toLong() and 0xFFFFFFFFL
    private fun ascii(n: Int) = String(bytes(n), Charsets.ISO_8859_1)
    private fun skip(n: Int) {
        buf.position(buf.position() + n)
    }

    private fun bytes(n: Int): ByteArray {
        if (n < 0 || n > buf.remaining()) throw IOException("Fichier PSD tronqué")
        return ByteArray(n).also { buf.get(it) }
    }

    private companion object {
        /** Encodage des noms courts, dont l'identifiant diffère entre Android et la JVM. */
        val MAC_ROMAN: Charset = listOf("x-MacRoman", "macintosh").firstNotNullOfOrNull {
            runCatching { Charset.forName(it) }.getOrNull()
        } ?: Charsets.ISO_8859_1
        const val MAX_PIXELS = 100_000_000L
        val SIGNATURES = setOf("8BIM", "8B64")
        val LONG_KEYS = setOf("LMsk", "Lr16", "Lr32", "Layr", "Mt16", "Mt32", "Mtrn", "Alph", "FMsk", "lnk2", "FEid", "FXid", "PxSD")
    }
}
