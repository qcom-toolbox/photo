package com.qcomtoolbox.calques.render

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import com.qcomtoolbox.calques.R
import com.qcomtoolbox.calques.data.writeAtomically
import java.io.File
import java.io.IOException

data class FontEntry(val key: String, val label: String, val typeface: Typeface)

/** Polices livrées avec l'application, plus celles importées par l'utilisateur. */
class FontLibrary(private val context: Context) {
    private val dir = File(context.filesDir, "fonts").apply { mkdirs() }

    private val bundled: List<FontEntry> = listOf(
        FontEntry("outfit", "Outfit", res(R.font.outfit)),
        FontEntry("montserrat", "Montserrat", res(R.font.montserrat)),
        FontEntry("anton", "Anton", res(R.font.anton)),
        FontEntry("bebas", "Bebas Neue", res(R.font.bebas_neue)),
        FontEntry("bangers", "Bangers", res(R.font.bangers)),
        FontEntry("playfair", "Playfair", res(R.font.playfair_display)),
        FontEntry("abril", "Abril Fatface", res(R.font.abril_fatface)),
        FontEntry("lobster", "Lobster", res(R.font.lobster)),
        FontEntry("pacifico", "Pacifico", res(R.font.pacifico)),
        FontEntry("caveat", "Caveat", res(R.font.caveat)),
        FontEntry("marker", "Marker", res(R.font.permanent_marker)),
        FontEntry("pixel", "Pixel", res(R.font.press_start_2p)),
        FontEntry("sans", "Système", Typeface.SANS_SERIF),
        FontEntry("serif", "Serif", Typeface.SERIF),
        FontEntry("mono", "Mono", Typeface.MONOSPACE),
    )

    @Volatile
    var fonts: List<FontEntry> = bundled + imported()
        private set

    fun typeface(key: String): Typeface = (fonts.firstOrNull { it.key == key } ?: bundled.first()).typeface

    fun import(uri: Uri, displayName: String): FontEntry {
        val base = displayName.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} _-]"), "").ifBlank { "Police" }
        val target = File(dir, "$base.ttf")
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("Police illisible")
        val probe = File(context.cacheDir, "probe.ttf").apply { writeBytes(bytes) }
        try {
            // Font.Builder lève une exception sur un fichier invalide, contrairement à Typeface.
            android.graphics.fonts.Font.Builder(probe).build()
        } finally {
            probe.delete()
        }
        writeAtomically(target) { it.write(bytes) }
        fonts = bundled + imported()
        return fonts.first { it.key == keyOf(target) }
    }

    private fun imported(): List<FontEntry> = dir.listFiles().orEmpty().filter { it.extension == "ttf" }.sortedBy { it.name }
        .mapNotNull { file ->
            runCatching { FontEntry(keyOf(file), file.nameWithoutExtension, Typeface.createFromFile(file)) }.getOrNull()
        }

    private fun keyOf(file: File) = "file:" + file.name
    private fun res(id: Int): Typeface = context.resources.getFont(id)
}
