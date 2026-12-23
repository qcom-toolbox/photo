package com.qcomtoolbox.calques.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.min

/** Passage du document à l'écran : écran = document × [zoom] + [offset]. */
class Viewport {
    var zoom by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    private var area = Rect.Zero
    private var docWidth = 0
    private var docHeight = 0
    private var fitPending = true

    fun toDoc(p: Offset) = (p - offset) / zoom
    fun toScreen(p: Offset) = p * zoom + offset

    fun requestFit() {
        fitPending = true
        layout(area, docWidth, docHeight)
    }

    /** [area] est la partie de la vue non recouverte par l'interface. */
    fun layout(area: Rect, width: Int, height: Int) {
        val changed = area != this.area || width != docWidth || height != docHeight
        this.area = area
        docWidth = width
        docHeight = height
        if ((changed || fitPending) && area.width > 0 && area.height > 0 && width > 0) {
            fitPending = false
            zoom = fitZoom()
            offset = area.center - Offset(width * zoom / 2, height * zoom / 2)
        }
    }

    private fun fitZoom() = min(area.width / docWidth, area.height / docHeight)

    fun gesture(centroid: Offset, pan: Offset, scale: Float) {
        val fit = fitZoom()
        val next = (zoom * scale).coerceIn(fit * 0.3f, maxOf(fit * 40, 8f))
        val anchor = (centroid - offset) / zoom
        zoom = next
        val moved = centroid + pan - anchor * next
        // Le document ne peut pas sortir complètement de l'écran.
        val margin = 80f
        offset = Offset(
            moved.x.coerceIn(minOf(area.left + margin - docWidth * next, area.right - margin), area.right - margin),
            moved.y.coerceIn(minOf(area.top + margin - docHeight * next, area.bottom - margin), area.bottom - margin),
        )
    }
}
