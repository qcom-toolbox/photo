package com.qcomtoolbox.calques.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/**
 * État complet et immuable d'un projet. Les images ne sont référencées que par nom de fichier,
 * et un fichier n'est jamais réécrit : l'annulation consiste à revenir à un ancien [Document].
 */
@Serializable
data class Document(
    val width: Int,
    val height: Int,
    /** Couleur ARGB du fond, ou null pour un fond transparent. */
    val background: Int? = null,
    /** Du plus bas au plus haut. */
    val layers: List<Layer> = emptyList(),
) {
    fun layer(id: String?): Layer? = if (id == null) null else layers.firstOrNull { it.id == id }

    fun update(id: String, block: (Layer) -> Layer): Document =
        copy(layers = layers.map { if (it.id == id) block(it) else it })

    fun assets(): Set<String> = layers.flatMapTo(mutableSetOf()) { it.content.assets() }
}

@Serializable
data class Layer(
    val id: String = newId(),
    val name: String,
    val content: Content,
    val transform: Transform,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val opacity: Float = 1f,
    val blend: Blend = Blend.NORMAL,
    val adjust: Adjust = Adjust(),
    val shadow: Shadow? = null,
)

/** Place le centre du contenu en ([cx], [cy]) dans l'espace du document. */
@Serializable
data class Transform(
    val cx: Float,
    val cy: Float,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotation: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
)

@Serializable
data class Adjust(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val temperature: Float = 0f,
    val hue: Float = 0f,
) {
    val isIdentity get() = this == Adjust()
}

/** Distance et flou sont relatifs au plus grand côté du calque, pour suivre ses redimensionnements. */
@Serializable
data class Shadow(
    val color: Int = 0xFF000000.toInt(),
    val opacity: Float = 0.6f,
    val angle: Float = 45f,
    val distance: Float = 0.04f,
    val blur: Float = 0.03f,
)

@Serializable
sealed interface Content {
    fun assets(): List<String> = emptyList()

    /** [original] garde l'image d'avant détourage, pour pouvoir restaurer des zones effacées. */
    @Serializable
    @SerialName("raster")
    data class Raster(
        val asset: String,
        val width: Int,
        val height: Int,
        val original: String? = null,
    ) : Content {
        override fun assets() = listOfNotNull(asset, original)
    }

    @Serializable
    @SerialName("text")
    data class Text(
        val text: String,
        val font: String = "outfit",
        val size: Float = 96f,
        val color: Int = 0xFFFFFFFF.toInt(),
        val bold: Boolean = false,
        val italic: Boolean = false,
        val align: Align = Align.CENTER,
        val letterSpacing: Float = 0f,
        val lineSpacing: Float = 1f,
        /** Épaisseur relative à la taille du texte ; 0 = pas de contour. */
        val outline: Float = 0f,
        val outlineColor: Int = 0xFF000000.toInt(),
        val background: Int? = null,
    ) : Content

    @Serializable
    @SerialName("vector")
    data class Vector(
        val asset: String,
        val width: Float,
        val height: Float,
        val tint: Int? = null,
    ) : Content {
        override fun assets() = listOf(asset)
    }

    @Serializable
    @SerialName("shape")
    data class Shape(
        val kind: ShapeKind,
        val width: Float,
        val height: Float,
        val fill: Int? = 0xFFC8F169.toInt(),
        val stroke: Int? = null,
        val strokeWidth: Float = 12f,
        /** Arrondi des coins, de 0 à 1. */
        val corner: Float = 0f,
    ) : Content
}

@Serializable
enum class Align { LEFT, CENTER, RIGHT }

@Serializable
enum class ShapeKind { RECTANGLE, ELLIPSE, TRIANGLE, STAR, HEART, HEXAGON, BUBBLE, ARROW, LINE }

/** Modes de fusion, avec leur code dans le format PSD. */
@Serializable
enum class Blend(val psd: String) {
    NORMAL("norm"),
    MULTIPLY("mul "),
    SCREEN("scrn"),
    OVERLAY("over"),
    DARKEN("dark"),
    LIGHTEN("lite"),
    COLOR_DODGE("div "),
    COLOR_BURN("idiv"),
    HARD_LIGHT("hLit"),
    SOFT_LIGHT("sLit"),
    DIFFERENCE("diff"),
    EXCLUSION("smud"),
    ADD("lddg"),
    HUE("hue "),
    SATURATION("sat "),
    COLOR("colr"),
    LUMINOSITY("lum ");

    companion object {
        fun fromPsd(key: String) = entries.firstOrNull { it.psd == key } ?: NORMAL
    }
}

@Serializable
data class ProjectMeta(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val width: Int,
    val height: Int,
    val layerCount: Int,
)

@Serializable
data class ProjectFile(val meta: ProjectMeta, val document: Document)
