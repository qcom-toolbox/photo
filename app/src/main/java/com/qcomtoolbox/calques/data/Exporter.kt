package com.qcomtoolbox.calques.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.psd.PsdBridge
import com.qcomtoolbox.calques.render.LayerRenderer
import java.io.File
import java.io.IOException
import java.io.OutputStream

enum class ExportFormat(val label: String, val extension: String, val mime: String) {
    PNG("PNG", "png", "image/png"),
    JPEG("JPEG", "jpg", "image/jpeg"),
    WEBP("WebP", "webp", "image/webp"),
    PSD("PSD", "psd", "image/vnd.adobe.photoshop"),
}

data class ExportOptions(val format: ExportFormat, val quality: Int = 92, val scale: Float = 1f)

class Exporter(private val context: Context, private val renderer: LayerRenderer, private val psd: PsdBridge) {

    /** Enregistre dans la galerie, ou dans Téléchargements pour un PSD. */
    fun save(doc: Document, store: AssetStore, name: String, options: ExportOptions): Uri {
        val isPsd = options.format == ExportFormat.PSD
        val collection = if (isPsd) MediaStore.Downloads.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val folder = if (isPsd) Environment.DIRECTORY_DOWNLOADS else Environment.DIRECTORY_PICTURES
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName(name, options.format))
            put(MediaStore.MediaColumns.MIME_TYPE, options.format.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Calques")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Enregistrement refusé par le système")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Enregistrement impossible")).use { write(doc, store, options, it) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** Écrit un fichier temporaire et renvoie une adresse partageable avec d'autres applications. */
    fun share(doc: Document, store: AssetStore, name: String, options: ExportOptions): Uri {
        val dir = File(context.cacheDir, "share").apply {
            deleteRecursively()
            mkdirs()
        }
        val file = File(dir, fileName(name, options.format))
        file.outputStream().buffered().use { write(doc, store, options, it) }
        return FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }

    fun write(doc: Document, store: AssetStore, options: ExportOptions, out: OutputStream) {
        if (options.format == ExportFormat.PSD) return psd.export(doc, store, out)
        var bitmap = renderer.renderDocument(doc, store, options.scale)
        val format = when (options.format) {
            ExportFormat.JPEG -> {
                // Le JPEG ne connaît pas la transparence : sans cela, le fond deviendrait noir.
                bitmap = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                    Canvas(it).run {
                        drawColor(Color.WHITE)
                        drawBitmap(bitmap, 0f, 0f, null)
                    }
                }
                Bitmap.CompressFormat.JPEG
            }
            @Suppress("DEPRECATION")
            ExportFormat.WEBP -> Bitmap.CompressFormat.WEBP
            else -> Bitmap.CompressFormat.PNG
        }
        if (!bitmap.compress(format, options.quality, out)) throw IOException("Compression impossible")
    }

    private fun fileName(name: String, format: ExportFormat): String {
        val safe = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(80).ifEmpty { "Calques" }
        return "$safe.${format.extension}"
    }
}
