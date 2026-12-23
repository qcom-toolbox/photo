package com.qcomtoolbox.calques

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.test.core.app.ApplicationProvider
import com.qcomtoolbox.calques.data.AssetStore
import com.qcomtoolbox.calques.model.Blend
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.model.Shadow
import com.qcomtoolbox.calques.model.ShapeKind
import com.qcomtoolbox.calques.model.Transform
import java.io.File

val app: CalquesApp get() = ApplicationProvider.getApplicationContext<Application>() as CalquesApp

fun tempDir(name: String) = File(app.cacheDir, "$name-${System.nanoTime()}").apply { mkdirs() }

const val SVG = """<svg xmlns="http://www.w3.org/2000/svg" width="100" height="50">
<rect width="100" height="50" fill="#ff0000"/><circle cx="50" cy="25" r="20" fill="#00ff00"/></svg>"""

fun photo(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
    val paint = Paint().apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(20, 60, 160), Color.rgb(250, 160, 60), Shader.TileMode.CLAMP)
    }
    Canvas(it).drawPaint(paint)
}

/** Un calque de chaque type, avec effets. */
fun sampleDocument(store: AssetStore, w: Int = 540, h: Int = 720): Document = Document(
    w, h, background = Color.WHITE,
    layers = listOf(
        Layer(name = "Photo", content = store.put(photo(400, 300)), transform = Transform(w / 2f, h * .3f, 1.1f, 1.1f, -4f), shadow = Shadow()),
        Layer(name = "Étoile", content = Content.Shape(ShapeKind.STAR, 200f, 200f, stroke = Color.BLACK), transform = Transform(w * .25f, h * .7f), opacity = .8f),
        Layer(name = "Vecteur", content = store.importSvg(SVG.toByteArray()), transform = Transform(w * .7f, h * .72f, 2f, 2f, 15f), blend = Blend.MULTIPLY),
        Layer(name = "Titre", content = Content.Text("Été à la mer", size = 70f, font = "pacifico", outline = .1f), transform = Transform(w / 2f, h * .5f), shadow = Shadow()),
    ),
)

fun assertClose(message: String, expected: Bitmap, actual: Bitmap, tolerance: Int = 6, allowedShare: Double = 0.01) {
    check(expected.width == actual.width && expected.height == actual.height) { "$message : tailles différentes" }
    var bad = 0
    for (y in 0 until expected.height) for (x in 0 until expected.width) {
        val a = expected.getPixel(x, y)
        val b = actual.getPixel(x, y)
        if (listOf(24, 16, 8, 0).any { kotlin.math.abs((a ushr it and 255) - (b ushr it and 255)) > tolerance }) bad++
    }
    val share = bad.toDouble() / (expected.width * expected.height)
    check(share <= allowedShare) { "$message : ${share * 100} % de pixels différents" }
}
