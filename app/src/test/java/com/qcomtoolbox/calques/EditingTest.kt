package com.qcomtoolbox.calques

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import com.qcomtoolbox.calques.data.AssetStore
import com.qcomtoolbox.calques.data.ExportFormat
import com.qcomtoolbox.calques.data.ExportOptions
import com.qcomtoolbox.calques.editor.CropGrab
import com.qcomtoolbox.calques.editor.EditorState
import com.qcomtoolbox.calques.editor.Fit
import com.qcomtoolbox.calques.editor.PaintAction
import com.qcomtoolbox.calques.editor.snapAngle
import com.qcomtoolbox.calques.editor.snapAxis
import com.qcomtoolbox.calques.image.FloodFill
import com.qcomtoolbox.calques.image.PaintSession
import com.qcomtoolbox.calques.image.PaintTool
import com.qcomtoolbox.calques.image.Stroke
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.model.ShapeKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
class EditingTest {
    private fun editor(build: (AssetStore) -> Document = ::sampleDocument): EditorState {
        val id = app.projects.create("Test", build)
        val project = app.projects.read(id)
        val store = app.projects.assets(id).also { it.load(project.document) }
        return EditorState(project.meta, project.document, store, app.projects, app.renderer, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
    }

    @Test
    fun `annuler et retablir reviennent aux memes etats`() {
        val e = editor()
        val before = e.doc
        e.addShape(ShapeKind.HEART)
        e.addText("Bonjour")
        val after = e.doc
        assertEquals(before.layers.size + 2, after.layers.size)
        e.undo(); e.undo()
        assertEquals(before, e.doc)
        assertFalse(e.canUndo)
        e.redo(); e.redo()
        assertEquals(after, e.doc)
    }

    @Test
    fun `un geste continu ne compte que pour une etape`() {
        val e = editor()
        val before = e.doc
        val id = before.layers[0].id
        repeat(20) { i -> e.liveLayer(id) { it.copy(opacity = 1 - i / 40f) } }
        e.endLive()
        e.undo()
        assertEquals(before, e.doc)
    }

    @Test
    fun `le projet se rouvre a l identique`() = runBlocking {
        val e = editor()
        e.addText("Sauvé")
        e.close()
        assertEquals(e.doc, app.projects.read(e.meta.id).document)
        assertTrue(app.projects.thumbnail(e.meta.id).length() > 0)
        val copy = app.projects.duplicate(e.meta.id, "Copie")
        app.projects.delete(e.meta.id)
        val store = app.projects.assets(copy)
        val doc = app.projects.read(copy).document
        store.load(doc)
        assertEquals("Copie", app.projects.list().first { it.id == copy }.name)
    }

    @Test
    fun `dessiner puis annuler restaure les fichiers image`() {
        val e = editor()
        val photo = e.doc.layers[0]
        e.startPaint(photo.id, cut = true)
        val mode = e.paint!!
        val stroke = e.newStroke(mode)!!.apply { points += PointF(50f, 50f); points += PointF(120f, 80f) }
        e.commitStroke(mode, stroke)
        e.finishPaint()
        val cut = e.doc.layers[0].content as Content.Raster
        assertEquals("garde l'original pour restaurer", (photo.content as Content.Raster).asset, cut.original)
        assertEquals(0, Color.alpha(e.store.requireBitmap(cut).getPixel(80, 62)))
        e.undo()
        assertEquals(photo, e.doc.layers[0])
        assertEquals(255, Color.alpha(e.store.bitmap(photo.content.asset)!!.getPixel(80, 62)))

        e.redo()
        e.startPaint(photo.id, cut = true)
        val again = e.paint!!.apply { action = PaintAction.RESTORE; size = .5f; softness = 0f }
        e.commitStroke(again, e.newStroke(again)!!.apply { points += PointF(80f, 62f) })
        assertEquals("restauration après coup", 255, Color.alpha(again.session.bitmap.getPixel(80, 62)))
    }

    @Test
    fun `nouveau dessin annule ne laisse aucun calque`() {
        val e = editor()
        val before = e.doc
        e.startDrawing()
        assertEquals(before.layers.size + 1, e.displayed.layers.size)
        e.finishPaint()
        assertEquals(before, e.doc)
    }

    @Test
    fun `historique de retouche`() {
        val s = PaintSession(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888), null)
        for (tool in listOf(PaintTool.PEN, PaintTool.MARKER, PaintTool.NEON, PaintTool.ARROW, PaintTool.RECTANGLE, PaintTool.ELLIPSE)) {
            val before = s.bitmap.copy(Bitmap.Config.ARGB_8888, false)
            s.commit(Stroke(tool, Color.RED, 8f, 1f, .5f).apply { points += PointF(10f, 10f); points += PointF(90f, 90f) })
            assertFalse("$tool dessine", s.bitmap.sameAs(before))
            val after = s.bitmap.copy(Bitmap.Config.ARGB_8888, false)
            s.undo()
            assertTrue("$tool annulé", s.bitmap.sameAs(before))
            s.redo()
            assertTrue("$tool rétabli", s.bitmap.sameAs(after))
        }
        s.lasso(listOf(PointF(20f, 20f), PointF(80f, 20f), PointF(80f, 80f), PointF(20f, 80f)), keepInside = false)
        assertEquals(0, s.bitmap.getPixel(50, 50))
        s.undo()
        assertNotEquals(0, s.bitmap.getPixel(50, 50))
        s.lasso(listOf(PointF(20f, 20f), PointF(80f, 20f), PointF(80f, 80f), PointF(20f, 80f)), keepInside = true)
        assertEquals(0, s.bitmap.getPixel(10, 10))
        assertNotEquals(0, s.bitmap.getPixel(50, 50))
    }

    @Test
    fun `baguette limitee a la zone touchee`() {
        // Deux zones blanches séparées par une colonne noire.
        val w = 9
        val argb = IntArray(w * 5) { if (it % w == 4) Color.BLACK else Color.WHITE }
        val near = FloodFill.select(argb, w, 5, 0, 0, 30, contiguous = true)
        assertEquals(20, near.count { it })
        assertEquals(40, FloodFill.select(argb, w, 5, 0, 0, 30, contiguous = false).count { it })
        FloodFill.erase(argb, w, 5, near)
        assertEquals(0, Color.alpha(argb[0]))
        assertEquals(255, Color.alpha(argb[8]))
    }

    @Test
    fun `fusion et pixellisation gardent le rendu`() {
        val e = editor()
        val before = app.renderer.renderDocument(e.doc, e.store)
        e.rasterize(e.doc.layers[3].id)
        assertClose("pixellisation", before, app.renderer.renderDocument(e.doc, e.store), tolerance = 40, allowedShare = .02)
        e.mergeDown(e.doc.layers[1].id)
        assertEquals(3, e.doc.layers.size)
        assertClose("fusion", before, app.renderer.renderDocument(e.doc, e.store), tolerance = 40, allowedShare = .02)
    }

    @Test
    fun `recadrages`() {
        val e = editor()
        val before = app.renderer.renderDocument(e.doc, e.store)
        e.startCrop(null)
        e.crop!!.rect = android.graphics.RectF(100f, 150f, 400f, 550f)
        e.applyCrop()
        assertEquals(300 to 400, e.doc.width to e.doc.height)
        assertClose("toile", Bitmap.createBitmap(before, 100, 150, 300, 400), app.renderer.renderDocument(e.doc, e.store))

        val photo = e.doc.layers[0]
        val corner = floatArrayOf(400f, 300f).also { app.renderer.matrix(photo).mapPoints(it) }
        e.startCrop(photo)
        e.crop!!.rect = android.graphics.RectF(200f, 100f, 400f, 300f)
        e.applyCrop()
        val cropped = e.doc.layers[0]
        val same = floatArrayOf(200f, 200f).also { app.renderer.matrix(cropped).mapPoints(it) }
        assertEquals("le reste de l'image ne bouge pas", corner[0], same[0], .01f)
        assertEquals(corner[1], same[1], .01f)
    }

    @Test
    fun `cadre au bon rapport et dans les limites`() {
        val start = CropGrab.centered(400f, 300f, 1f)
        assertEquals(300f, start.width(), .01f)
        for (x in -1..1) for (y in -1..1) for (d in listOf(-500f, -40f, 40f, 500f)) {
            val r = CropGrab(x, y).move(start, d, d, 400f, 300f, 1f)
            assertEquals(r.width(), r.height(), .01f)
            assertTrue("$x $y $d $r", r.left >= -.01f && r.top >= -.01f && r.right <= 400.01f && r.bottom <= 300.01f && r.width() > 1)
        }
    }

    @Test
    fun `aimantation et placement`() {
        assertEquals(90f to true, snapAngle(92f))
        assertEquals(0f to true, snapAngle(-2f))
        assertFalse(snapAngle(20f).second)
        assertEquals(50f to 50f, snapAxis(52f, 10f, 100f, 5f))
        assertEquals(10f to 0f, snapAxis(8f, 10f, 100f, 5f))
        assertNull(snapAxis(30f, 10f, 100f, 5f))
        val e = editor()
        val id = e.doc.layers[1].id
        e.fit(id, Fit.CONTAIN)
        val b = app.renderer.bounds(e.doc.layer(id)!!)
        assertEquals(e.doc.width.toFloat(), b.width(), .1f)
    }

    @Test
    fun `exports`() {
        val e = editor()
        for (format in ExportFormat.entries) {
            val out = ByteArrayOutputStream()
            app.exporter.write(e.doc, e.store, ExportOptions(format, scale = if (format == ExportFormat.PSD) 1f else .5f), out)
            assertTrue("$format", out.size() > 500)
        }
    }
}
