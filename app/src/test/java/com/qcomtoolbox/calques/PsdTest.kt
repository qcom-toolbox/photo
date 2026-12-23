package com.qcomtoolbox.calques

import android.graphics.Bitmap
import android.graphics.Color
import com.qcomtoolbox.calques.data.AssetStore
import com.qcomtoolbox.calques.model.Blend
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.psd.PackBits
import com.qcomtoolbox.calques.psd.PsdImage
import com.qcomtoolbox.calques.psd.PsdLayer
import com.qcomtoolbox.calques.psd.PsdLayerSource
import com.qcomtoolbox.calques.psd.PsdReader
import com.qcomtoolbox.calques.psd.PsdWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class PsdTest {
    private val dir by lazy { tempDir("psd") }

    private fun exported(doc: Document, store: AssetStore) =
        File(dir, "doc.psd").also { f -> f.outputStream().use { app.psd.export(doc, store, it) } }

    private fun layers(file: File) = mutableListOf<PsdLayer>().also { out -> PsdReader(file).use { r -> r.read({}, { out += it }) } }

    @Test
    fun `packbits restitue les donnees`() {
        val random = Random(1)
        repeat(200) {
            val src = ByteArray(random.nextInt(1, 700)) { if (random.nextInt(3) == 0) random.nextInt().toByte() else 7 }
            val packed = ByteArray(src.size + src.size / 128 + 2)
            val n = PackBits.encode(src, packed)
            val out = ByteArray(src.size)
            PackBits.decode(packed, 0, n, out, 0, out.size)
            assertArrayEquals(src, out)
        }
    }

    @Test
    fun `aller-retour complet garde les calques modifiables et le rendu`() {
        val store = AssetStore(File(dir, "a"))
        val doc = sampleDocument(store)
        val file = exported(doc, store)
        // Conservé pour pouvoir le contrôler avec un lecteur PSD indépendant.
        file.copyTo(File("build/sample.psd"), overwrite = true)
        val target = AssetStore(File(dir, "b"))
        val back = app.psd.import(file, target)

        assertEquals(doc.background, back.background)
        assertEquals(listOf("Ombre – Photo", "Photo", "Étoile", "Vecteur", "Titre"), back.layers.map { it.name })
        val (star, vector, title) = back.layers.takeLast(3)
        assertEquals(doc.layers[1].content, star.content)
        assertEquals(.8f, star.opacity, .01f)
        assertEquals(Blend.MULTIPLY, vector.blend)
        assertTrue(vector.content is Content.Vector)
        assertEquals("Été à la mer", (title.content as Content.Text).text)
        assertNotNull("l'ombre du titre reste un effet", title.shadow)
        assertClose("rendu", app.renderer.renderDocument(doc, store), app.renderer.renderDocument(back, target))
    }

    @Test
    fun `un texte retouche ailleurs redevient une image`() {
        val store = AssetStore(File(dir, "a"))
        val doc = sampleDocument(store).copy(background = null).let { it.copy(layers = it.layers.takeLast(1).map { l -> l.copy(shadow = null) }) }
        val original = layers(exported(doc, store)).single()
        val metadata = PsdReader(File(dir, "doc.psd")).use { r ->
            var bytes: ByteArray? = null
            r.read({ bytes = it.metadata }, {})
            bytes
        }
        fun rewrite(bitmap: Bitmap, dx: Int) = File(dir, "edited.psd").also { f ->
            f.outputStream().use { out ->
                PsdWriter(File(dir, "tmp")).write(
                    out, doc.width, doc.height,
                    listOf(PsdLayerSource("Titre", 1f, true, Blend.NORMAL) { PsdImage(original.left + dx, original.top, bitmap) }),
                    { Bitmap.createBitmap(doc.width, doc.height, Bitmap.Config.ARGB_8888) }, { metadata },
                )
            }
        }
        val moved = app.psd.import(rewrite(original.bitmap.copy(Bitmap.Config.ARGB_8888, true), 30), AssetStore(File(dir, "m"))).layers.single()
        assertTrue("déplacé mais intact : reste un texte", moved.content is Content.Text)
        assertEquals(doc.layers[0].transform.cx + 30, moved.transform.cx, .01f)

        val painted = original.bitmap.copy(Bitmap.Config.ARGB_8888, true).apply { setPixel(20, 20, Color.RED) }
        val edited = app.psd.import(rewrite(painted, 0), AssetStore(File(dir, "e"))).layers.single()
        assertTrue("pixels modifiés : devient une image", edited.content is Content.Raster)
    }

    @Test
    fun `fichiers invalides refuses proprement`() {
        val bad = File(dir, "bad.psd").apply { writeBytes(ByteArray(500) { it.toByte() }) }
        assertThrows(IOException::class.java) { layers(bad) }
        val store = AssetStore(File(dir, "a"))
        val good = exported(sampleDocument(store, 200, 200), store).readBytes()
        for (cut in listOf(30, 60, good.size / 3, good.size / 2)) {
            bad.writeBytes(good.copyOf(cut))
            assertThrows(IOException::class.java) { layers(bad) }
        }
    }
}
