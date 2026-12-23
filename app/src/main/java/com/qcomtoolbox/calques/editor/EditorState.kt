package com.qcomtoolbox.calques.editor

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qcomtoolbox.calques.data.AssetStore
import com.qcomtoolbox.calques.data.MAX_BITMAP_SIDE
import com.qcomtoolbox.calques.data.ProjectRepository
import com.qcomtoolbox.calques.image.PaintSession
import com.qcomtoolbox.calques.image.PaintTool
import com.qcomtoolbox.calques.image.Stroke
import com.qcomtoolbox.calques.model.Adjust
import com.qcomtoolbox.calques.model.Blend
import com.qcomtoolbox.calques.model.Content
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.model.ProjectMeta
import com.qcomtoolbox.calques.model.ShapeKind
import com.qcomtoolbox.calques.model.Transform
import com.qcomtoolbox.calques.model.newId
import com.qcomtoolbox.calques.render.LayerRenderer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Panel { TEXT, SHAPE, VECTOR, COLOR, SHADOW, BLEND, ARRANGE, CANVAS }

enum class Fit { CONTAIN, COVER, CENTER, RESET }

/** Outils du mode retouche ; ceux de [PaintTool] tracent, les autres agissent au toucher. */
enum class PaintAction(val tool: PaintTool? = null) {
    PEN(PaintTool.PEN), MARKER(PaintTool.MARKER), NEON(PaintTool.NEON), ERASER(PaintTool.ERASER), BUCKET,
    LINE(PaintTool.LINE), ARROW(PaintTool.ARROW), RECTANGLE(PaintTool.RECTANGLE), ELLIPSE(PaintTool.ELLIPSE),
    WAND, LASSO_ERASE, LASSO_KEEP, RESTORE(PaintTool.RESTORE);

    val isLasso get() = this == LASSO_ERASE || this == LASSO_KEEP
}

/** Retouche en cours d'un calque image, nouveau ou existant. */
class PaintMode(
    val session: PaintSession,
    val layer: Layer,
    /** Document affiché pendant la retouche ; contient [layer] même s'il n'est pas encore validé. */
    val preview: Document,
    val isCut: Boolean,
    val original: String?,
    val isNew: Boolean,
) {
    var action by mutableStateOf(if (isCut) PaintAction.ERASER else PaintAction.PEN)
    var color by mutableIntStateOf(0xFFFF5C5C.toInt())
    /** Épaisseur en fraction du plus grand côté du document. */
    var size by mutableStateOf(0.02f)
    var opacity by mutableStateOf(1f)
    var softness by mutableStateOf(if (isCut) 0.2f else 0f)
    var tolerance by mutableStateOf(0.15f)
    var contiguous by mutableStateOf(true)
    var live by mutableStateOf<Stroke?>(null)
    var lasso by mutableStateOf<List<PointF>>(emptyList())
    /** Incrémenté à chaque changement de pixels, pour redessiner. */
    var revision by mutableIntStateOf(0)
}

/** Recadrage du document, ou d'un calque image si [layer] n'est pas null. */
class CropMode(val layer: Layer?, val width: Float, val height: Float) {
    var rect by mutableStateOf(RectF(0f, 0f, width, height))
    var ratio by mutableStateOf<Float?>(null)
}

class EditorState(
    initialMeta: ProjectMeta,
    initialDoc: Document,
    val store: AssetStore,
    private val repository: ProjectRepository,
    val renderer: LayerRenderer,
    private val scope: CoroutineScope,
    /** Un seul fil : images et projet sont toujours écrits dans l'ordre. */
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    var meta by mutableStateOf(initialMeta)
        private set
    var doc by mutableStateOf(initialDoc)
        private set
    var selectedId by mutableStateOf<String?>(null)
        private set
    var panel by mutableStateOf<Panel?>(null)
    var paint by mutableStateOf<PaintMode?>(null)
        private set
    var crop by mutableStateOf<CropMode?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    /** Calque texte dont on saisit le contenu. */
    var editingText by mutableStateOf<String?>(null)
    /** Pipette active : reçoit la prochaine couleur touchée. */
    var picker by mutableStateOf<((Int) -> Unit)?>(null)
    val viewport = Viewport()

    val selected: Layer? get() = doc.layer(selectedId)
    val displayed: Document get() = paint?.preview ?: doc

    private val undoStack = ArrayDeque<Document>()
    private val redoStack = ArrayDeque<Document>()
    private var historyVersion by mutableIntStateOf(0)
    private var liveBase: Document? = null
    private var saveJob: Job? = null
    private var dirty = false

    val canUndo: Boolean get() = historyVersion >= 0 && undoStack.isNotEmpty()
    val canRedo: Boolean get() = historyVersion >= 0 && redoStack.isNotEmpty()

    // --- Historique --------------------------------------------------------------------------

    fun edit(block: (Document) -> Document) {
        endLive()
        val next = block(doc)
        if (next == doc) return
        push(doc)
        doc = next
        changed()
    }

    fun editLayer(id: String, block: (Layer) -> Layer) = edit { it.update(id, block) }

    /** Modification continue (geste, curseur) : une seule étape d'historique jusqu'à [endLive]. */
    fun live(block: (Document) -> Document) {
        if (liveBase == null) liveBase = doc
        doc = block(doc)
    }

    fun liveLayer(id: String, block: (Layer) -> Layer) = live { it.update(id, block) }

    fun endLive() {
        val base = liveBase ?: return
        liveBase = null
        if (base == doc) return
        push(base)
        changed()
    }

    private fun push(previous: Document) {
        undoStack.addLast(previous)
        if (undoStack.size > 80) undoStack.removeFirst()
        redoStack.clear()
        historyVersion++
    }

    private fun changed() {
        if (doc.layer(selectedId) == null) {
            selectedId = null
            if (panel != Panel.CANVAS) panel = null
        }
        store.trim(doc.assets())
        dirty = true
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(700)
            save()
        }
    }

    fun undo() = restore(undoStack, redoStack)
    fun redo() = restore(redoStack, undoStack)

    private fun restore(from: ArrayDeque<Document>, to: ArrayDeque<Document>) {
        endLive()
        val target = from.lastOrNull() ?: return
        run {
            withContext(io) { store.load(target) }
            // L'historique a pu bouger pendant le chargement.
            if (from.lastOrNull() !== target) return@run
            from.removeLast()
            to.addLast(doc)
            doc = target
            historyVersion++
            changed()
        }
    }

    suspend fun save() {
        if (!dirty) return
        dirty = false
        val snapshot = doc
        val currentMeta = meta
        try {
            val saved = withContext(io) { repository.save(currentMeta, snapshot, store) }
            meta = saved.copy(name = meta.name)
        } catch (e: CancellationException) {
            dirty = true
            throw e
        } catch (e: Exception) {
            dirty = true
            report("Sauvegarde impossible", e)
        }
    }

    /** Écrit immédiatement les dernières modifications, à la fermeture ou en arrière-plan. */
    fun flush() {
        endLive()
        saveJob?.cancel()
        scope.launch { save() }
    }

    suspend fun close() {
        endLive()
        saveJob?.cancel()
        save()
    }

    fun rename(name: String) {
        meta = meta.copy(name = name)
        dirty = true
        flush()
    }

    /** Exécute une opération longue en bloquant l'interface, et affiche l'erreur éventuelle. */
    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                message = "Mémoire insuffisante pour cette opération"
            } catch (e: Exception) {
                report("Opération impossible", e)
            } finally {
                busy = false
            }
        }
    }

    suspend fun <T> background(block: () -> T): T = withContext(io) { block() }

    private fun report(prefix: String, e: Exception) {
        Log.e("Calques", prefix, e)
        message = listOfNotNull(prefix, e.message).joinToString(" : ")
    }

    // --- Sélection et ajout ------------------------------------------------------------------

    fun select(id: String?) {
        if (id == selectedId) return
        endLive()
        selectedId = id
        panel = null
    }

    private fun add(layer: Layer, open: Panel? = null) {
        edit { d ->
            val at = d.layers.indexOfFirst { it.id == selectedId }.let { if (it < 0) d.layers.size else it + 1 }
            d.copy(layers = d.layers.toMutableList().apply { add(at, layer) })
        }
        selectedId = layer.id
        panel = open
    }

    private fun centered(scale: Float = 1f) = Transform(doc.width / 2f, doc.height / 2f, scale, scale)

    /** Échelle pour que le contenu occupe [fraction] du document. */
    private fun scaleFor(w: Float, h: Float, fraction: Float) = min(doc.width * fraction / w, doc.height * fraction / h)

    fun addPhotos(resolver: ContentResolver, uris: List<Uri>) = run {
        for (uri in uris) {
            val limit = (max(doc.width, doc.height) * 1.5f).roundToInt().coerceIn(1024, MAX_BITMAP_SIDE)
            val raster = background { store.importImage(resolver, uri, limit) }
            val w = raster.width.toFloat()
            val h = raster.height.toFloat()
            add(Layer(name = nextName("Photo"), content = raster, transform = centered(min(1f, scaleFor(w, h, 0.8f)))))
        }
    }

    fun replacePhoto(resolver: ContentResolver, uri: Uri) = run {
        val layer = selected ?: return@run
        val raster = background { store.importImage(resolver, uri, MAX_BITMAP_SIDE) }
        val old = renderer.size(layer.content)
        // La nouvelle image tient dans l'emplacement de l'ancienne.
        val k = min(old.width * layer.transform.scaleX / raster.width, old.height * layer.transform.scaleY / raster.height)
        editLayer(layer.id) { it.copy(content = raster, transform = it.transform.copy(scaleX = k, scaleY = k)) }
    }

    fun addVector(resolver: ContentResolver, uri: Uri) = run {
        val vector = background {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: error("fichier illisible")
            store.importSvg(bytes)
        }
        add(
            Layer(name = nextName("Vecteur"), content = vector, transform = centered(scaleFor(vector.width, vector.height, 0.6f))),
            Panel.VECTOR,
        )
    }

    fun addText(text: String) {
        val size = min(doc.width, doc.height) * 0.12f
        val dark = doc.background?.let { Color.luminance(it) > 0.5f } ?: false
        val content = Content.Text(text, size = size, color = if (dark) 0xFF101314.toInt() else Color.WHITE)
        val natural = renderer.size(content)
        add(
            Layer(
                name = textName(text),
                content = content,
                transform = centered(min(1f, scaleFor(natural.width, natural.height, 0.9f))),
            ),
            Panel.TEXT,
        )
    }

    fun setText(id: String, text: String) = editLayer(id) {
        val content = it.content as? Content.Text ?: return@editLayer it
        it.copy(name = if (it.name == textName(content.text)) textName(text) else it.name, content = content.copy(text = text))
    }

    private fun textName(text: String) = text.lineSequence().firstOrNull().orEmpty().take(24).ifBlank { "Texte" }

    fun addShape(kind: ShapeKind) {
        val side = min(doc.width, doc.height) * 0.4f
        val (w, h) = when (kind) {
            ShapeKind.LINE -> side * 1.5f to side * 0.04f
            ShapeKind.ARROW -> side * 1.3f to side * 0.6f
            ShapeKind.BUBBLE -> side * 1.3f to side
            else -> side to side
        }
        add(
            Layer(
                name = nextName("Forme"),
                content = Content.Shape(kind, w, h, strokeWidth = side * 0.05f),
                transform = centered(),
            ),
            Panel.SHAPE,
        )
    }

    private fun nextName(base: String): String {
        val taken = doc.layers.map { it.name }.toSet()
        return generateSequence(1) { it + 1 }.map { "$base $it" }.first { it !in taken }
    }

    // --- Opérations sur un calque ------------------------------------------------------------

    fun delete(id: String) = edit { d -> d.copy(layers = d.layers.filter { it.id != id }) }

    fun duplicate(id: String) {
        val source = doc.layer(id) ?: return
        val shift = min(doc.width, doc.height) * 0.04f
        val t = source.transform
        val copy = source.copy(id = newId(), name = source.name.removeSuffix(" copie") + " copie", transform = t.copy(cx = t.cx + shift, cy = t.cy + shift))
        selectedId = id
        add(copy)
    }

    /** Remplace l'ordre des calques, du plus bas au plus haut. */
    fun reorder(ids: List<String>) = edit { d ->
        val byId = d.layers.associateBy { it.id }
        val ordered = ids.mapNotNull { byId[it] }
        if (ordered.size == d.layers.size) d.copy(layers = ordered) else d
    }

    /** Place le calque à l'index [to] (0 = tout en bas), sans clore l'étape d'historique. */
    fun moveLive(id: String, to: Int) = live { d ->
        val layer = d.layer(id) ?: return@live d
        d.copy(layers = d.layers.filter { it.id != id }.toMutableList().apply { add(to, layer) })
    }

    fun fit(id: String, fit: Fit) = editLayer(id) { layer ->
        val t = layer.transform
        if (fit == Fit.RESET) return@editLayer layer.copy(transform = t.copy(rotation = 0f, scaleY = t.scaleX, flipH = false, flipV = false))
        if (fit == Fit.CENTER) return@editLayer layer.copy(transform = t.copy(cx = doc.width / 2f, cy = doc.height / 2f))
        val b = renderer.bounds(layer)
        val kx = doc.width / b.width()
        val ky = doc.height / b.height()
        val k = if (fit == Fit.CONTAIN) min(kx, ky) else max(kx, ky)
        layer.copy(transform = t.copy(cx = doc.width / 2f, cy = doc.height / 2f, scaleX = t.scaleX * k, scaleY = t.scaleY * k))
    }

    private fun rasterized(layer: Layer): Layer {
        val s = renderer.size(layer.content)
        val t = layer.transform
        val w = s.width * t.scaleX
        val h = s.height * t.scaleY
        val k = min(1f, MAX_BITMAP_SIDE / max(w, h))
        val bitmap = Bitmap.createBitmap(
            (w * k).roundToInt().coerceAtLeast(1), (h * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
        )
        Canvas(bitmap).apply {
            scale(bitmap.width / s.width, bitmap.height / s.height)
            renderer.drawContent(this, layer.content, store)
        }
        return layer.copy(
            content = store.put(bitmap),
            transform = t.copy(scaleX = w / bitmap.width, scaleY = h / bitmap.height),
        )
    }

    fun rasterize(id: String) = run {
        val layer = doc.layer(id) ?: return@run
        val result = background { rasterized(layer) }
        panel = null
        editLayer(id) { result }
    }

    fun mergeDown(id: String) = run {
        val index = doc.layers.indexOfFirst { it.id == id }
        if (index < 1) return@run
        val top = doc.layers[index]
        val below = doc.layers[index - 1]
        val current = doc
        val merged = background {
            val pair = Document(
                current.width, current.height,
                layers = listOf(below.copy(blend = Blend.NORMAL, visible = true), top.copy(visible = true)),
            )
            val k = min(1f, MAX_BITMAP_SIDE.toFloat() / max(current.width, current.height))
            val bitmap = renderer.renderDocument(pair, store, k)
            below.copy(
                content = store.put(bitmap),
                transform = Transform(
                    current.width / 2f, current.height / 2f,
                    current.width / bitmap.width.toFloat(), current.height / bitmap.height.toFloat(),
                ),
                opacity = 1f, adjust = Adjust(), shadow = null, visible = true,
            )
        }
        edit { d -> d.copy(layers = d.layers.filter { it.id != id }.map { if (it.id == below.id) merged else it }) }
        selectedId = below.id
    }

    // --- Document ----------------------------------------------------------------------------

    /** Change la taille du document autour de son centre. */
    fun resize(width: Int, height: Int, scaleContent: Boolean) {
        edit { d ->
            val k = if (scaleContent) min(width / d.width.toFloat(), height / d.height.toFloat()) else 1f
            d.copy(
                width = width,
                height = height,
                layers = d.layers.map {
                    val t = it.transform
                    it.copy(
                        transform = t.copy(
                            cx = width / 2f + (t.cx - d.width / 2f) * k,
                            cy = height / 2f + (t.cy - d.height / 2f) * k,
                            scaleX = t.scaleX * k,
                            scaleY = t.scaleY * k,
                        ),
                    )
                },
            )
        }
        viewport.requestFit()
    }

    fun sampleColor(x: Float, y: Float): Int {
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(pixel)
        canvas.translate(-x, -y)
        renderer.drawDocument(canvas, displayed, store)
        return pixel.getPixel(0, 0) or 0xFF000000.toInt()
    }

    // --- Recadrage ---------------------------------------------------------------------------

    fun startCrop(layer: Layer?) {
        endLive()
        panel = null
        crop = if (layer == null) {
            selectedId = null
            CropMode(null, doc.width.toFloat(), doc.height.toFloat())
        } else {
            val s = renderer.size(layer.content)
            CropMode(layer, s.width, s.height)
        }
    }

    fun cancelCrop() {
        crop = null
    }

    fun applyCrop() {
        val mode = crop ?: return
        val r = Rect()
        mode.rect.round(r)
        if (!r.intersect(0, 0, mode.width.roundToInt(), mode.height.roundToInt()) || r.width() < 1 || r.height() < 1) return cancelCrop()
        val layer = mode.layer
        if (layer == null) {
            crop = null
            edit { d ->
                d.copy(
                    width = r.width(), height = r.height(),
                    layers = d.layers.map {
                        it.copy(transform = it.transform.copy(cx = it.transform.cx - r.left, cy = it.transform.cy - r.top))
                    },
                )
            }
            viewport.requestFit()
            return
        }
        run {
            val content = layer.content as Content.Raster
            val cropped = background {
                fun cut(name: String): Content.Raster {
                    val source = store.requireBitmap(name, content.width, content.height)
                    return store.put(Bitmap.createBitmap(source, r.left, r.top, r.width(), r.height()).copy(Bitmap.Config.ARGB_8888, false))
                }
                cut(content.asset).copy(original = content.original?.let { cut(it).asset })
            }
            val center = floatArrayOf(r.exactCenterX(), r.exactCenterY())
            renderer.matrix(layer).mapPoints(center)
            crop = null
            editLayer(layer.id) { it.copy(content = cropped, transform = it.transform.copy(cx = center[0], cy = center[1])) }
        }
    }

    // --- Dessin et détourage -----------------------------------------------------------------

    fun startDrawing() = run {
        val k = min(1f, MAX_BITMAP_SIDE.toFloat() / max(doc.width, doc.height))
        val w = (doc.width * k).roundToInt().coerceAtLeast(1)
        val h = (doc.height * k).roundToInt().coerceAtLeast(1)
        val session = background { PaintSession(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), null) }
        val layer = Layer(
            name = nextName("Dessin"),
            content = Content.Raster("", w, h),
            transform = Transform(doc.width / 2f, doc.height / 2f, doc.width / w.toFloat(), doc.height / h.toFloat()),
        )
        panel = null
        val at = doc.layers.indexOfFirst { it.id == selectedId }.let { if (it < 0) doc.layers.size else it + 1 }
        val preview = doc.copy(layers = doc.layers.toMutableList().apply { add(at, layer) })
        paint = PaintMode(session, layer, preview, isCut = false, original = null, isNew = true)
    }

    /** Retouche un calque image ; [cut] ouvre les outils de détourage plutôt que ceux de dessin. */
    fun startPaint(id: String, cut: Boolean) = run {
        val source = doc.layer(id) ?: return@run
        val layer = if (source.content is Content.Raster) source else background { rasterized(source) }
        val content = layer.content as Content.Raster
        val original = content.original ?: content.asset
        val session = background {
            PaintSession(store.requireBitmap(content), store.requireBitmap(original, content.width, content.height))
        }
        panel = null
        paint = PaintMode(session, layer, doc.update(id) { layer }, cut, original, isNew = false)
    }

    fun cancelPaint() {
        paint = null
        store.trim(doc.assets())
    }

    fun finishPaint() {
        val mode = paint ?: return
        if (!mode.session.isModified) return cancelPaint()
        run {
            val content = background { store.put(mode.session.bitmap) }.copy(original = mode.original)
            paint = null
            val layer = mode.layer.copy(content = content)
            edit { mode.preview.update(layer.id) { layer } }
            selectedId = layer.id
        }
    }

    fun paintUndo() = paint?.let {
        it.session.undo()
        it.revision++
    }

    fun paintRedo() = paint?.let {
        it.session.redo()
        it.revision++
    }

    /** Matrice document → pixels du calque retouché. */
    fun paintInverse(mode: PaintMode): Matrix = Matrix().also { renderer.matrix(mode.layer).invert(it) }

    fun newStroke(mode: PaintMode): Stroke? {
        val tool = mode.action.tool ?: return null
        val t = mode.layer.transform
        val width = mode.size * max(doc.width, doc.height) / ((t.scaleX + t.scaleY) / 2)
        return Stroke(tool, mode.color, width.coerceAtLeast(0.5f), mode.opacity, mode.softness)
    }

    fun commitStroke(mode: PaintMode, stroke: Stroke) {
        mode.session.commit(stroke)
        mode.live = null
        mode.revision++
    }

    fun commitLasso(mode: PaintMode, points: List<PointF>) {
        mode.session.lasso(points, keepInside = mode.action == PaintAction.LASSO_KEEP)
        mode.lasso = emptyList()
        mode.revision++
    }

    fun paintTap(mode: PaintMode, x: Int, y: Int) = run {
        val tolerance = (mode.tolerance * 255).roundToInt()
        // Le rendu lit ce bitmap : on ne le modifie qu'en dehors d'un geste, sous l'indicateur d'attente.
        background {
            when (mode.action) {
                PaintAction.WAND -> mode.session.erase(x, y, tolerance, mode.contiguous)
                PaintAction.BUCKET -> mode.session.fill(x, y, tolerance, withOpacity(mode.color, mode.opacity))
                else -> Unit
            }
        }
        mode.revision++
    }

    private fun withOpacity(color: Int, opacity: Float) =
        (color and 0xFFFFFF) or ((Color.alpha(color) * opacity).roundToInt() shl 24)
}
