package com.qcomtoolbox.calques.psd

import android.graphics.Bitmap
import com.qcomtoolbox.calques.model.Blend
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.CRC32

/** Ressource « plug-in » du format PSD : les autres logiciels la conservent ou l'ignorent. */
const val CALQUES_RESOURCE_ID = 4217

class PsdImage(val left: Int, val top: Int, val bitmap: Bitmap)

class PsdLayerSource(
    val name: String,
    val opacity: Float,
    val visible: Boolean,
    val blend: Blend,
    /** Appelé une seule fois ; le bitmap est recyclé dès qu'il est écrit, pour limiter la mémoire. */
    val render: () -> PsdImage,
)

/** Empreinte d'un calque écrit, qui permet de savoir à la relecture s'il a été modifié ailleurs. */
data class PsdWrittenLayer(val crc: Long, val left: Int, val top: Int)

/** Écrit un PSD RVB 8 bits avec calques, compressé en PackBits. */
class PsdWriter(private val tempFile: File) {

    fun write(
        output: OutputStream,
        width: Int,
        height: Int,
        layers: List<PsdLayerSource>,
        composite: () -> Bitmap,
        metadata: (List<PsdWrittenLayer>) -> ByteArray?,
    ) {
        require(width <= 30000 && height <= 30000) { "Image trop grande pour le format PSD" }
        try {
            // Les pixels passent par un fichier temporaire car leur taille précède les données.
            val records = ByteArrayOutputStream()
            val written = mutableListOf<PsdWrittenLayer>()
            tempFile.outputStream().buffered(1 shl 16).use { pixels ->
                DataOutputStream(records).use { out ->
                    for (layer in layers) written += writeLayer(out, pixels, layer)
                }
            }
            val out = DataOutputStream(output.buffered(1 shl 16))
            val merged = composite()
            val opaque = isOpaque(merged)

            out.writeBytes("8BPS")
            out.writeShort(1)
            out.write(ByteArray(6))
            out.writeShort(if (opaque) 3 else 4)
            out.writeInt(height)
            out.writeInt(width)
            out.writeShort(8)
            out.writeShort(3)
            out.writeInt(0)

            val resources = resources(metadata(written))
            out.writeInt(resources.size)
            out.write(resources)

            var infoLength = 2L + records.size() + tempFile.length()
            val padding = (infoLength % 2).toInt()
            infoLength += padding
            require(infoLength + 8 < Int.MAX_VALUE) { "Projet trop lourd pour le format PSD" }
            if (layers.isEmpty()) {
                out.writeInt(0)
            } else {
                out.writeInt((infoLength + 8).toInt())
                out.writeInt(infoLength.toInt())
                // Négatif : le premier canal alpha de l'image fusionnée est sa transparence.
                out.writeShort(if (opaque) layers.size else -layers.size)
                records.writeTo(out)
                tempFile.inputStream().use { it.copyTo(out) }
                repeat(padding) { out.writeByte(0) }
                out.writeInt(0)
            }
            writeComposite(out, merged, if (opaque) 3 else 4)
            merged.recycle()
            out.flush()
        } finally {
            tempFile.delete()
        }
    }

    private fun writeLayer(out: DataOutputStream, pixels: OutputStream, layer: PsdLayerSource): PsdWrittenLayer {
        val image = layer.render()
        val bitmap = image.bitmap
        val w = bitmap.width
        val h = bitmap.height
        val argb = IntArray(w * h)
        bitmap.getPixels(argb, 0, w, 0, 0, w, h)
        bitmap.recycle()

        val lengths = SHIFTS.map { shift ->
            val data = compress(argb, w, h, shift)
            pixels.write(byteArrayOf(0, 1))
            pixels.write(data.counts)
            data.rows.writeTo(pixels)
            2 + data.counts.size + data.rows.size()
        }

        out.writeInt(image.top)
        out.writeInt(image.left)
        out.writeInt(image.top + h)
        out.writeInt(image.left + w)
        out.writeShort(4)
        CHANNEL_IDS.forEachIndexed { i, id ->
            out.writeShort(id)
            out.writeInt(lengths[i])
        }
        out.writeBytes("8BIM")
        out.writeBytes(layer.blend.psd)
        out.writeByte((layer.opacity * 255 + 0.5f).toInt().coerceIn(0, 255))
        out.writeByte(0)
        out.writeByte(if (layer.visible) 8 else 10)
        out.writeByte(0)

        val extra = ByteArrayOutputStream()
        DataOutputStream(extra).run {
            writeInt(0)
            writeInt(0)
            // Nom court en octets, complété à un multiple de 4, puis nom Unicode complet.
            val short = layer.name.map { if (it.code in 32..126) it.code.toByte() else '_'.code.toByte() }.take(31).toByteArray()
            writeByte(short.size)
            write(short)
            repeat((4 - (short.size + 1) % 4) % 4) { writeByte(0) }
            writeBytes("8BIMluni")
            val name = layer.name.take(255)
            val size = 4 + name.length * 2
            val pad = (4 - size % 4) % 4
            writeInt(size + pad)
            writeInt(name.length)
            writeChars(name)
            repeat(pad) { writeByte(0) }
        }
        out.writeInt(extra.size())
        extra.writeTo(out)
        return PsdWrittenLayer(pixelCrc(argb), image.left, image.top)
    }

    private fun writeComposite(out: DataOutputStream, bitmap: Bitmap, channels: Int) {
        val w = bitmap.width
        val h = bitmap.height
        val argb = IntArray(w * h)
        bitmap.getPixels(argb, 0, w, 0, 0, w, h)
        val shifts = listOf(16, 8, 0, 24).take(channels)
        val data = shifts.map { compress(argb, w, h, it) }
        out.writeShort(1)
        data.forEach { out.write(it.counts) }
        data.forEach { it.rows.writeTo(out) }
    }

    private fun resources(metadata: ByteArray?): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        fun resource(id: Int, data: ByteArray) {
            out.writeBytes("8BIM")
            out.writeShort(id)
            out.writeShort(0)
            out.writeInt(data.size)
            out.write(data)
            if (data.size % 2 == 1) out.writeByte(0)
        }
        val resolution = ByteArrayOutputStream()
        DataOutputStream(resolution).run {
            repeat(2) {
                writeInt(72 shl 16)
                writeShort(1)
                writeShort(1)
            }
        }
        resource(1005, resolution.toByteArray())
        metadata?.let { resource(CALQUES_RESOURCE_ID, it) }
        return bytes.toByteArray()
    }

    private class Compressed(val counts: ByteArray, val rows: ByteArrayOutputStream)

    private fun compress(argb: IntArray, w: Int, h: Int, shift: Int): Compressed {
        val counts = ByteArray(h * 2)
        val rows = ByteArrayOutputStream(w * h / 4 + 64)
        val row = ByteArray(w)
        val packed = ByteArray(w + w / 128 + 2)
        for (y in 0 until h) {
            val start = y * w
            for (x in 0 until w) row[x] = (argb[start + x] ushr shift).toByte()
            val n = PackBits.encode(row, packed)
            counts[y * 2] = (n ushr 8).toByte()
            counts[y * 2 + 1] = n.toByte()
            rows.write(packed, 0, n)
        }
        return Compressed(counts, rows)
    }

    private fun isOpaque(bitmap: Bitmap): Boolean {
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            for (p in row) if (p ushr 24 != 255) return false
        }
        return true
    }

    private companion object {
        val CHANNEL_IDS = listOf(-1, 0, 1, 2)
        val SHIFTS = listOf(24, 16, 8, 0)
    }
}

/** Empreinte des pixels visibles ; la couleur des pixels transparents est ignorée. */
fun pixelCrc(argb: IntArray): Long {
    val crc = CRC32()
    val buffer = ByteArray(4096)
    var n = 0
    for (p in argb) {
        val v = if (p ushr 24 == 0) 0 else p
        buffer[n++] = (v ushr 24).toByte()
        buffer[n++] = (v ushr 16).toByte()
        buffer[n++] = (v ushr 8).toByte()
        buffer[n++] = v.toByte()
        if (n == buffer.size) {
            crc.update(buffer, 0, n)
            n = 0
        }
    }
    crc.update(buffer, 0, n)
    return crc.value
}

object PackBits {
    /** Compresse [src] dans [dst] et renvoie le nombre d'octets écrits. */
    fun encode(src: ByteArray, dst: ByteArray): Int {
        var i = 0
        var o = 0
        val n = src.size
        while (i < n) {
            var run = 1
            while (i + run < n && run < 128 && src[i + run] == src[i]) run++
            if (run >= 3) {
                dst[o++] = (1 - run).toByte()
                dst[o++] = src[i]
                i += run
            } else {
                val start = i
                while (i < n && i - start < 128) {
                    if (i + 2 < n && src[i] == src[i + 1] && src[i] == src[i + 2]) break
                    i++
                }
                dst[o++] = (i - start - 1).toByte()
                src.copyInto(dst, o, start, i)
                o += i - start
            }
        }
        return o
    }

    /** Décompresse src[from, to) dans [dst] à partir de [at], sans jamais déborder de [count] octets. */
    fun decode(src: ByteArray, from: Int, to: Int, dst: ByteArray, at: Int, count: Int) {
        var i = from
        var o = at
        val end = at + count
        while (i < to && o < end) {
            val c = src[i++].toInt()
            if (c >= 0) {
                val len = minOf(c + 1, to - i, end - o)
                src.copyInto(dst, o, i, i + len)
                i += c + 1
                o += len
            } else if (c != -128) {
                if (i >= to) return
                val len = minOf(1 - c, end - o)
                dst.fill(src[i++], o, o + len)
                o += len
            }
        }
    }
}
