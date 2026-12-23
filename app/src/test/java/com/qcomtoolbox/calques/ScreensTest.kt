package com.qcomtoolbox.calques

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.qcomtoolbox.calques.editor.EditorScreen
import com.qcomtoolbox.calques.editor.EditorState
import com.qcomtoolbox.calques.editor.LayerList
import com.qcomtoolbox.calques.editor.ExportOptionsContent
import com.qcomtoolbox.calques.editor.Handle
import com.qcomtoolbox.calques.editor.Panel
import com.qcomtoolbox.calques.editor.selectionFrame
import com.qcomtoolbox.calques.home.HomeActions
import com.qcomtoolbox.calques.home.HomeContent
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.ui.CalquesTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Parcourt les écrans et en garde une image dans build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr-w411dp-h891dp-xhdpi")
class ScreensTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(content: @Composable () -> Unit) = rule.setContent { CalquesTheme { Surface(content = content) } }

    private fun capture(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView.findViewById<View>(android.R.id.content)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun editor(): EditorState {
        val id = app.projects.create("Vacances") { sampleDocument(it) }
        val project = app.projects.read(id)
        val store = app.projects.assets(id).also { it.load(project.document) }
        return EditorState(project.meta, project.document, store, app.projects, app.renderer, CoroutineScope(Dispatchers.Main.immediate), Dispatchers.Unconfined)
    }

    private fun actions() = HomeActions(app.projects::thumbnail, {}, { _, _ -> }, {}, {}, {}, {}, { _, _, _ -> })

    @Test
    fun `galerie`() {
        app.projects.create("Vacances") { sampleDocument(it) }
        app.projects.create("Affiche concert") { store -> sampleDocument(store, 800, 600).let { it.copy(layers = it.layers.takeLast(3), background = 0xFF223355.toInt()) } }
        app.projects.create("Sticker") { store -> sampleDocument(store, 500, 500).let { it.copy(layers = it.layers.drop(1).take(1), background = null) } }
        show { HomeContent(app.projects.list(), false, actions()) }
        rule.onNodeWithText("3 projets").assertExists()
        capture("galerie")
    }

    @Test
    fun `galerie vide`() {
        show { HomeContent(emptyList(), false, actions()) }
        rule.onNodeWithText("Choisir une photo").assertIsEnabled()
        capture("galerie-vide")
    }

    @Test
    fun `editeur et panneaux`() {
        val state = editor()
        show { EditorScreen(state, {}, { _, _ -> }) }
        capture("editeur")
        rule.onNodeWithContentDescription("Titre").performClick()
        capture("selection")
        for ((name, panel) in listOf("texte" to Panel.TEXT, "couleurs" to Panel.COLOR, "ombre" to Panel.SHADOW, "fusion" to Panel.BLEND, "placement" to Panel.ARRANGE)) {
            rule.runOnUiThread { state.panel = panel }
            capture("panneau-$name")
        }
        rule.onNodeWithContentDescription("Terminé").performClick()
        rule.runOnUiThread { state.select(null); state.panel = Panel.CANVAS }
        capture("panneau-toile")
        rule.runOnUiThread { state.panel = null; state.startCrop(null) }
        capture("recadrage")
        rule.runOnUiThread { state.cancelCrop(); state.startPaint(state.doc.layers[0].id, cut = true) }
        capture("detourage")
    }

    @Test
    fun `calques et export`() {
        val state = editor()
        show { androidx.compose.foundation.layout.Column { LayerList(state) {}; ExportOptionsContent(state.doc) { _, _ -> } } }
        capture("calques-export")
        rule.onNodeWithText("PSD").performClick()
        val order = state.doc.layers.map { it.name }
        rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Déplacer"), useUnmergedTree = true)[0].performTouchInput {
            down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, 16f)) }; up()
        }
        rule.waitForIdle()
        assertEquals("le calque du haut est descendu d'un cran", listOf(order[0], order[1], order[3], order[2]), state.doc.layers.map { it.name })
    }

    @Test
    fun `gestes sur la toile`() {
        val state = editor()
        show { EditorScreen(state, {}, { _, _ -> }) }
        rule.waitForIdle()
        val canvas = rule.onNodeWithTag("canvas")
        val star = state.doc.layers[1]
        fun at(cx: Float, cy: Float) = state.viewport.toScreen(androidx.compose.ui.geometry.Offset(cx, cy))

        canvas.performTouchInput { down(at(star.transform.cx, star.transform.cy)); up() }
        rule.waitForIdle()
        assertEquals("toucher sélectionne", star.id, state.selectedId)

        canvas.performTouchInput {
            down(at(star.transform.cx, star.transform.cy)); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(8f, -11f)) }; up()
        }
        rule.waitForIdle()
        val moved = state.selected!!.transform
        assertEquals(star.transform.cx + 80 / state.viewport.zoom, moved.cx, 24f)
        assertEquals(star.transform.cy - 110 / state.viewport.zoom, moved.cy, 24f)

        val frame = selectionFrame(state, state.selected!!, 68f)
        canvas.performTouchInput {
            down(frame.handle(Handle.SCALE)); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(8f, 8f)) }; up()
        }
        rule.waitForIdle()
        assertTrue("poignée agrandit", state.selected!!.transform.scaleX > 1.2f)

        rule.runOnUiThread { state.undo(); state.undo() }
        rule.waitForIdle()
        assertEquals(star.transform, state.doc.layers[1].transform)

        rule.runOnUiThread { state.select(null) }
        rule.waitForIdle()
        rule.onNodeWithText("Dessin").performScrollTo().performClick()
        rule.waitForIdle()
        canvas.performTouchInput {
            down(at(100f, 100f)); repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(12f, if (it % 6 < 3) 14f else -10f)) }; up()
        }
        capture("dessin")
        rule.onNodeWithContentDescription("Terminé").performClick()
        rule.waitForIdle()
        assertEquals(5, state.doc.layers.size)

        val zoom = state.viewport.zoom
        rule.runOnUiThread { state.select(null) }
        canvas.performTouchInput {
            down(0, center); down(1, center + androidx.compose.ui.geometry.Offset(60f, 0f))
            repeat(10) { moveBy(1, androidx.compose.ui.geometry.Offset(12f, 0f)) }
            up(0); up(1)
        }
        rule.waitForIdle()
        val zoomed = state.viewport.zoom
        assertNotEquals("pincer zoome", zoom, zoomed)
        rule.runOnUiThread { state.panel = Panel.CANVAS }
        rule.waitForIdle()
        assertEquals("ouvrir un panneau garde le zoom", zoomed, state.viewport.zoom, 0f)
    }

    @Test
    fun `document vide`() {
        val id = app.projects.create("Vide") { Document(1080, 1920, android.graphics.Color.WHITE) }
        val p = app.projects.read(id)
        val state = EditorState(p.meta, p.document, app.projects.assets(id), app.projects, app.renderer, CoroutineScope(Dispatchers.Main.immediate), Dispatchers.Unconfined)
        show { EditorScreen(state, {}, { _, _ -> }) }
        capture("editeur-vide")
    }

    private fun railDrag(name: String, dy: Float) {
        rule.onNodeWithContentDescription(name).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(0f, dy / 12)) }
        }
    }

    @Test
    fun `barre laterale change la hauteur des calques`() {
        val state = editor()
        show { EditorScreen(state, {}, { _, _ -> }) }
        rule.waitForIdle()
        fun names() = state.doc.layers.map { it.name }
        assertEquals(listOf("Photo", "Étoile", "Vecteur", "Titre"), names())

        // Deux vignettes plus bas : 2 x 51 dp, a 2 px par dp.
        railDrag("Titre", 204f)
        assertEquals("la toile suit pendant le geste", listOf("Photo", "Titre", "Étoile", "Vecteur"), names())
        capture("barre-glissement")
        rule.onNodeWithContentDescription("Titre").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(listOf("Photo", "Titre", "Étoile", "Vecteur"), names())

        railDrag("Photo", -600f)
        rule.onNodeWithContentDescription("Photo").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("s'arrete au sommet", listOf("Titre", "Étoile", "Vecteur", "Photo"), names())

        rule.runOnUiThread { state.undo() }
        rule.waitForIdle()
        assertEquals("un geste = une annulation", listOf("Photo", "Titre", "Étoile", "Vecteur"), names())

        rule.onNodeWithContentDescription("Étoile").performClick()
        rule.waitForIdle()
        assertEquals("Étoile", state.selected!!.name)
    }

    @Test
    fun `barre laterale defile pour atteindre un calque hors de vue`() {
        val state = editor()
        rule.runOnUiThread { repeat(12) { state.duplicate(state.doc.layers.first().id) } }
        show { EditorScreen(state, {}, { _, _ -> }) }
        rule.waitForIdle()
        val top = state.doc.layers.last()
        // Maintenu sous le bas de la barre, le calque descend jusqu'au fond.
        railDrag(top.name, 1200f)
        rule.waitForIdle()
        capture("barre-defilement")
        assertEquals(top.id, state.doc.layers.first().id)
        assertEquals(16, state.doc.layers.map { it.id }.toSet().size)
    }

    @Test
    fun `a propos et licences`() {
        show { HomeContent(emptyList(), false, actions()) }
        rule.onNodeWithContentDescription("À propos").performClick()
        rule.onNodeWithText("Licences").performClick()
        rule.waitUntil(5000) { rule.onAllNodes(androidx.compose.ui.test.hasText("AndroidSVG", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }
}
