package com.qcomtoolbox.calques.data

import android.graphics.Bitmap
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.model.ProjectFile
import com.qcomtoolbox.calques.model.ProjectMeta
import com.qcomtoolbox.calques.model.newId
import com.qcomtoolbox.calques.render.LayerRenderer
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.max

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }

/** Un dossier par projet : `project.json`, `thumb.webp` et `assets/`. */
class ProjectRepository(private val root: File, private val renderer: LayerRenderer) {
    init {
        root.mkdirs()
    }

    private fun dir(id: String) = File(root, id)
    private fun json(id: String) = File(dir(id), "project.json")
    fun thumbnail(id: String) = File(dir(id), "thumb.webp")
    fun assets(id: String) = AssetStore(File(dir(id), "assets"))

    fun list(): List<ProjectMeta> = root.listFiles().orEmpty()
        .mapNotNull { runCatching { read(it.name).meta }.getOrNull() }
        .sortedByDescending { it.updatedAt }

    fun read(id: String): ProjectFile = AppJson.decodeFromString(json(id).readText())

    /**
     * Crée un projet ; [build] reçoit le stockage d'images et renvoie le document initial.
     * Le dossier est supprimé si la création échoue.
     */
    fun create(name: String, build: (AssetStore) -> Document): String {
        val id = newId()
        try {
            val store = assets(id)
            val doc = build(store)
            val now = System.currentTimeMillis()
            save(ProjectMeta(id, name, now, now, doc.width, doc.height, doc.layers.size), doc, store)
            return id
        } catch (e: Throwable) {
            delete(id)
            throw e
        }
    }

    fun save(meta: ProjectMeta, doc: Document, store: AssetStore): ProjectMeta {
        val updated = meta.copy(
            updatedAt = System.currentTimeMillis(),
            width = doc.width,
            height = doc.height,
            layerCount = doc.layers.size,
        )
        write(ProjectFile(updated, doc))
        val scale = minOf(1f, THUMB_SIDE / max(doc.width, doc.height))
        val thumb = renderer.renderDocument(doc, store, scale)
        writeAtomically(thumbnail(meta.id)) { thumb.compress(Bitmap.CompressFormat.WEBP, 85, it) }
        return updated
    }

    fun rename(id: String, name: String) {
        val project = read(id)
        write(project.copy(meta = project.meta.copy(name = name)))
    }

    fun duplicate(id: String, name: String): String {
        val copy = newId()
        try {
            dir(id).copyRecursively(dir(copy))
            val now = System.currentTimeMillis()
            val project = read(id)
            write(project.copy(meta = project.meta.copy(id = copy, name = name, createdAt = now, updatedAt = now)))
            return copy
        } catch (e: Throwable) {
            delete(copy)
            throw e
        }
    }

    fun delete(id: String) {
        dir(id).deleteRecursively()
    }

    private fun write(project: ProjectFile) {
        dir(project.meta.id).mkdirs()
        writeAtomically(json(project.meta.id)) {
            it.write(AppJson.encodeToString(ProjectFile.serializer(), project).toByteArray())
        }
    }

    private companion object {
        const val THUMB_SIDE = 640f
    }
}
