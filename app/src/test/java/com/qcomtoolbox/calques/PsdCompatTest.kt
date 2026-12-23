package com.qcomtoolbox.calques

import android.graphics.Bitmap
import com.qcomtoolbox.calques.psd.PsdLayer
import com.qcomtoolbox.calques.psd.PsdReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.math.abs

/** Fichiers produits par psd-tools, pour ne pas seulement relire ce que nous écrivons. */
@RunWith(RobolectricTestRunner::class)
class PsdCompatTest {
    private fun read(name: String): List<PsdLayer> {
        val file = File(tempDir("compat"), name)
        javaClass.getResourceAsStream("/psd/$name")!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        return mutableListOf<PsdLayer>().also { out -> PsdReader(file).use { r -> r.read({}, { out += it }) } }
    }

    private fun assertGradient(bitmap: Bitmap, expected: (Int, Int) -> List<Int>) {
        assertEquals(64 to 48, bitmap.width to bitmap.height)
        for ((x, y) in listOf(0 to 0, 10 to 5, 33 to 20, 63 to 47)) {
            val p = bitmap.getPixel(x, y)
            val actual = listOf(p ushr 16 and 255, p ushr 8 and 255, p and 255)
            assertTrue("($x, $y) $actual", expected(x, y).zip(actual).all { (a, b) -> abs(a - b) <= 2 })
        }
    }

    @Test
    fun `calques et groupe pour chaque compression`() {
        for (c in listOf("raw", "rle", "zip", "zip_with_prediction")) {
            val (back, spot) = read("groupe-$c.psd")
            assertEquals("fond", back.name)
            assertGradient(back.bitmap) { x, y -> listOf(x * 4, y * 5, (x + y) * 2) }
            assertEquals("tâche", spot.name)
            assertEquals(30 to 10, spot.left to spot.top)
            assertEquals("opacité du groupe", 128 / 255f, spot.opacity, .01f)
            assertEquals(160, spot.bitmap.getPixel(5, 5) ushr 24)
        }
    }

    @Test
    fun `image aplatie en gris et en CMJN`() {
        assertGradient(read("fusion-cmyk.psd").single().bitmap) { x, y -> listOf(x * 4, y * 5, (x + y) * 2) }
        assertGradient(read("fusion-l.psd").single().bitmap) { x, y ->
            val l = (x * 4 * 299 + y * 5 * 587 + (x + y) * 2 * 114) / 1000
            listOf(l, l, l)
        }
    }
}
