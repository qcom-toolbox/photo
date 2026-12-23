package com.qcomtoolbox.calques

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.qcomtoolbox.calques.data.AssetStore
import com.qcomtoolbox.calques.data.ExportFormat
import com.qcomtoolbox.calques.data.ExportOptions
import com.qcomtoolbox.calques.data.MAX_BITMAP_SIDE
import com.qcomtoolbox.calques.editor.EditorState
import com.qcomtoolbox.calques.editor.displayName
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.model.Layer
import com.qcomtoolbox.calques.model.ProjectMeta
import com.qcomtoolbox.calques.model.Transform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

class MainViewModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as CalquesApp
    private val resolver = application.contentResolver

    /** Survit à la fermeture de l'écran, pour que la dernière sauvegarde aille toujours au bout. */
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** null tant que la liste n'est pas chargée. */
    var projects by mutableStateOf<List<ProjectMeta>?>(null)
        private set
    var editor by mutableStateOf<EditorState?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    /** Fichier prêt à être partagé ; consommé par l'activité. */
    var shareRequest by mutableStateOf<Pair<Uri, String>?>(null)

    init {
        viewModelScope.launch {
            reload()
            // Android a pu tuer l'application pendant une retouche : on y retourne.
            saved.get<String>(OPEN)?.let { open(it) }
        }
    }

    private suspend fun reload() {
        projects = withContext(Dispatchers.IO) { app.projects.list() }
    }

    fun thumbnail(id: String): File = app.projects.thumbnail(id)

    private fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                message = "Mémoire insuffisante pour cette opération"
            } catch (e: Exception) {
                Log.e("Calques", "Opération impossible", e)
                message = e.message ?: "Opération impossible"
            } finally {
                busy = false
            }
        }
    }

    private suspend fun load(id: String) {
        val state = withContext(Dispatchers.IO) {
            val project = app.projects.read(id)
            val store = app.projects.assets(id)
            store.collectGarbage(project.document)
            store.load(project.document)
            EditorState(project.meta, project.document, store, app.projects, app.renderer, saveScope)
        }
        saved[OPEN] = id
        editor = state
    }

    fun open(id: String) = work { load(id) }

    fun close() {
        val state = editor ?: return
        if (busy || state.busy) return
        work {
            state.close()
            saved.remove<String>(OPEN)
            editor = null
            reload()
        }
    }

    private suspend fun create(name: String, build: (AssetStore) -> Document) {
        editor?.close()
        editor = null
        val id = withContext(Dispatchers.IO) { app.projects.create(name, build) }
        reload()
        load(id)
    }

    fun createBlank(width: Int, height: Int, background: Int?) = work {
        create(defaultName()) { Document(width, height, background) }
    }

    /** Ouvre une image, un SVG ou un PSD comme nouveau projet. */
    fun createFrom(uri: Uri) = work {
        val name = withContext(Dispatchers.IO) { displayName(app, uri) }
        val header = withContext(Dispatchers.IO) {
            resolver.openInputStream(uri)?.use { input ->
                val bytes = ByteArray(1024)
                val n = input.read(bytes)
                String(bytes, 0, maxOf(n, 0), Charsets.ISO_8859_1)
            } ?: throw IOException("Fichier illisible")
        }
        val title = name.substringBeforeLast('.').ifBlank { defaultName() }
        val isSvg = "<svg" in header || name.endsWith(".svg", true) || name.endsWith(".svgz", true)
        when {
            header.startsWith("8BPS") -> create(title, buildFromPsd(uri))
            isSvg -> create(title) { store ->
                val vector = store.importSvg(resolver.openInputStream(uri)!!.use { it.readBytes() })
                val k = 2048f / maxOf(vector.width, vector.height)
                val w = (vector.width * k).toInt().coerceAtLeast(1)
                val h = (vector.height * k).toInt().coerceAtLeast(1)
                Document(w, h, layers = listOf(Layer(name = "Vecteur 1", content = vector, transform = Transform(w / 2f, h / 2f, k, k))))
            }
            else -> create(if (title.all(Char::isDigit)) defaultName() else title) { store ->
                val image = store.importImage(resolver, uri, MAX_BITMAP_SIDE)
                Document(
                    image.width, image.height,
                    layers = listOf(Layer(name = "Photo 1", content = image, transform = Transform(image.width / 2f, image.height / 2f))),
                )
            }
        }
    }

    private fun buildFromPsd(uri: Uri): (AssetStore) -> Document = { store ->
        val file = File.createTempFile("import", ".psd", app.cacheDir)
        try {
            resolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            app.psd.import(file, store)
        } finally {
            file.delete()
        }
    }

    fun rename(id: String, name: String) = change { app.projects.rename(id, name) }
    fun duplicate(meta: ProjectMeta) = change { app.projects.duplicate(meta.id, meta.name.removeSuffix(" (copie)") + " (copie)") }
    fun delete(id: String) = change { app.projects.delete(id) }

    private fun change(block: () -> Unit) = work {
        withContext(Dispatchers.IO) { block() }
        reload()
    }

    fun export(options: ExportOptions, share: Boolean) {
        val state = editor ?: return
        state.run {
            val doc = state.doc
            val name = state.meta.name
            if (share) {
                shareRequest = state.background { app.exporter.share(doc, state.store, name, options) } to options.format.mime
            } else {
                state.background { app.exporter.save(doc, state.store, name, options) }
                message = if (options.format == ExportFormat.PSD) "Enregistré dans Téléchargements/Calques" else "Enregistré dans la galerie, album Calques"
            }
        }
    }

    /** Fichier reçu d'une autre application par « Ouvrir avec » ou « Partager ». */
    fun handle(intent: Intent?) {
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: return
        createFrom(uri)
    }

    fun flush() = editor?.flush()

    override fun onCleared() {
        flush()
    }

    private fun defaultName() = "Projet du " + SimpleDateFormat("d MMM à HH:mm", Locale.FRENCH).format(Date())

    private companion object {
        const val OPEN = "openProject"
    }
}
