package com.qcomtoolbox.calques

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.qcomtoolbox.calques.data.AssetStore
import com.qcomtoolbox.calques.editor.EditorScreen
import com.qcomtoolbox.calques.editor.EditorState
import com.qcomtoolbox.calques.editor.Panel
import com.qcomtoolbox.calques.home.HomeActions
import com.qcomtoolbox.calques.home.HomeContent
import com.qcomtoolbox.calques.model.Blend
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.model.Shadow
import com.qcomtoolbox.calques.model.ShapeKind
import com.qcomtoolbox.calques.model.Transform
import com.qcomtoolbox.calques.ui.CalquesTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Fabrique les images de la fiche publique, à recopier dans fastlane/metadata. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr-w411dp-h891dp-xxhdpi")
class StoreTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun landscape(top: String, middle: String, bottom: String, hill: String) = """
        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1080 1350">
        <defs><linearGradient id="s" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="$top"/>
        <stop offset=".55" stop-color="$middle"/><stop offset="1" stop-color="$bottom"/></linearGradient></defs>
        <rect width="1080" height="1350" fill="url(#s)"/>
        <path d="M0 900 L190 700 L330 820 L560 560 L760 800 L900 690 L1080 860 V1350 H0Z" fill="$hill" opacity=".45"/>
        <path d="M0 1050 L240 860 L470 1010 L700 830 L1080 1060 V1350 H0Z" fill="$hill" opacity=".7"/>
        <path d="M0 1180 C300 1040 620 1240 1080 1100 V1350 H0Z" fill="$hill"/></svg>"""

    private fun text(s: String, font: String, size: Float, color: Long, y: Float, shadow: Shadow? = Shadow(), rotation: Float = 0f) =
        Layer(name = s, content = Content.Text(s, font, size, color.toInt()), transform = Transform(540f, y, rotation = rotation), shadow = shadow)

    private fun poster(store: AssetStore, svg: String, vararg layers: Layer) = Document(
        1080, 1350, layers = listOf(Layer(name = "Paysage", content = store.importSvg(svg.toByteArray()), transform = Transform(540f, 675f))) + layers,
    )

    private fun sun(color: Long, x: Float, y: Float, size: Float) = Layer(
        name = "Soleil", content = Content.Shape(ShapeKind.ELLIPSE, size, size, color.toInt()), transform = Transform(x, y), blend = Blend.SCREEN, opacity = .9f,
    )

    private fun sunset(store: AssetStore) = poster(
        store, landscape("#2b2d6e", "#e4577a", "#ffc371", "#231a45"),
        sun(0xFFFFE29A, 850f, 760f, 200f),
        text("ROAD TRIP", "anton", 230f, 0xFFFFFFFF, 330f),
        text("Été 2026", "pacifico", 130f, 0xFFFFDD3C, 570f, rotation = -6f),
    )

    private fun project(name: String, build: (AssetStore) -> Document) = app.projects.create(name, build)
    private fun show(content: @Composable () -> Unit) = rule.setContent { CalquesTheme { Surface(content = content) } }

    private fun capture(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView.findViewById<View>(android.R.id.content)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        save(name, bitmap)
    }

    private fun save(name: String, bitmap: Bitmap) = File("build/screens/boutique").apply { mkdirs() }
        .resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test
    fun galerie() {
        project("Sticker coeur") { Document(1000, 900, layers = listOf(
            Layer(name = "Coeur", content = Content.Shape(ShapeKind.HEART, 700f, 640f, 0xFFFF5C7A.toInt(), -1, 40f), transform = Transform(500f, 450f), shadow = Shadow()),
            text("Merci", "lobster", 210f, 0xFFFFFFFF, 420f, null).let { it.copy(transform = it.transform.copy(cx = 500f)) },
        )) }
        project("Festival") { store -> poster(store, landscape("#06283d", "#1f7a8c", "#bfdbf7", "#04151f"), sun(0xFFFFFFFF, 300f, 330f, 180f),
            text("NUIT BLEUE", "bebas", 300f, 0xFFFFFFFF, 600f), text("samedi 20 h", "caveat", 140f, 0xFFC8F169, 820f)) }
        project("Bonne fête") { store -> poster(store, landscape("#ffe29a", "#ffa99f", "#ff719a", "#7a2048"),
            text("Bonne\nfête !", "lobster", 260f, 0xFFFFFFFF, 480f)) }
        project("Road trip", ::sunset)
        show { HomeContent(app.projects.list(), false, HomeActions(app.projects::thumbnail, {}, { _, _ -> }, {}, {}, {}, {}, { _, _, _ -> })) }
        capture("1")
    }

    @Test
    fun editeur() {
        val p = app.projects.read(project("Road trip", ::sunset))
        val store = app.projects.assets(p.meta.id).also { it.load(p.document) }
        val state = EditorState(p.meta, p.document, store, app.projects, app.renderer, CoroutineScope(Dispatchers.Main.immediate), Dispatchers.Unconfined)
        show { EditorScreen(state, {}, { _, _ -> }) }
        rule.waitForIdle()
        rule.runOnUiThread { state.select(state.doc.layers.last().id) }
        capture("2")
        rule.runOnUiThread { state.panel = Panel.TEXT }
        capture("3")
        rule.runOnUiThread { state.select(null); state.startDrawing() }
        capture("4")
    }

    @Test
    fun icone() {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).run {
            drawColor(0xFF0E1112.toInt())
            // Zone visible d'une icône adaptative : 72 dp au centre de 108.
            app.getDrawable(R.drawable.ic_launcher_foreground)!!.apply { setBounds(-128, -128, 640, 640) }.draw(this)
        }
        save("icon", bitmap)
    }
}
