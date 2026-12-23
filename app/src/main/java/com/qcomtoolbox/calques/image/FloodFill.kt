package com.qcomtoolbox.calques.image

import kotlin.math.abs
import kotlin.math.max

object FloodFill {
    /**
     * Pixels proches de la couleur en ([x], [y]). Avec [contiguous], seulement la zone d'un seul
     * tenant ; sinon toute l'image. [tolerance] va de 0 à 255.
     */
    fun select(argb: IntArray, w: Int, h: Int, x: Int, y: Int, tolerance: Int, contiguous: Boolean): BooleanArray {
        val mask = BooleanArray(w * h)
        if (x !in 0 until w || y !in 0 until h) return mask
        val target = argb[y * w + x]
        if (!contiguous) {
            for (i in argb.indices) mask[i] = near(argb[i], target, tolerance)
            return mask
        }
        // Remplissage par segments horizontaux : rapide et sans récursion.
        var stack = IntArray(1024)
        var size = 0
        fun push(i: Int) {
            if (size == stack.size) stack = stack.copyOf(size * 2)
            stack[size++] = i
        }
        push(y * w + x)
        while (size > 0) {
            val i = stack[--size]
            if (mask[i]) continue
            val row = i / w
            val start = row * w
            var l = i
            while (l > start && !mask[l - 1] && near(argb[l - 1], target, tolerance)) l--
            var r = i
            while (r < start + w - 1 && !mask[r + 1] && near(argb[r + 1], target, tolerance)) r++
            for (k in l..r) mask[k] = true
            for (shift in intArrayOf(-w, w)) {
                if (row == 0 && shift < 0 || row == h - 1 && shift > 0) continue
                var open = false
                for (k in l + shift..r + shift) {
                    val ok = !mask[k] && near(argb[k], target, tolerance)
                    if (ok && !open) push(k)
                    open = ok
                }
            }
        }
        return mask
    }

    /** Efface les pixels sélectionnés et adoucit le bord d'un pixel. */
    fun erase(argb: IntArray, w: Int, h: Int, mask: BooleanArray) = forEachCoverage(w, h, mask) { i, coverage ->
        val a = (argb[i] ushr 24) * (255 - coverage) / 255
        argb[i] = (a shl 24) or (argb[i] and 0xFFFFFF)
    }

    /** Peint [color] par-dessus les pixels sélectionnés, bord adouci. */
    fun fill(argb: IntArray, w: Int, h: Int, mask: BooleanArray, color: Int) = forEachCoverage(w, h, mask) { i, coverage ->
        argb[i] = over(color, coverage, argb[i])
    }

    private inline fun forEachCoverage(w: Int, h: Int, mask: BooleanArray, action: (Int, Int) -> Unit) {
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (mask[i]) {
                action(i, 255)
                continue
            }
            var n = 0
            if (x > 0 && mask[i - 1]) n++
            if (x < w - 1 && mask[i + 1]) n++
            if (y > 0 && mask[i - w]) n++
            if (y < h - 1 && mask[i + w]) n++
            if (n > 0) action(i, n * 40)
        }
    }

    private fun over(color: Int, coverage: Int, below: Int): Int {
        val sa = (color ushr 24) * coverage / 255
        val da = below ushr 24
        val a = sa + da * (255 - sa) / 255
        if (a == 0) return 0
        fun mix(shift: Int): Int {
            val s = color ushr shift and 0xFF
            val d = below ushr shift and 0xFF
            return ((s * sa * 255 + d * da * (255 - sa)) / (a * 255)).coerceIn(0, 255)
        }
        return (a shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    private fun near(p: Int, q: Int, tolerance: Int): Boolean {
        val pa = p ushr 24
        val qa = q ushr 24
        if (pa == 0 && qa == 0) return true
        return max(
            max(abs(pa - qa), abs((p ushr 16 and 0xFF) - (q ushr 16 and 0xFF))),
            max(abs((p ushr 8 and 0xFF) - (q ushr 8 and 0xFF)), abs((p and 0xFF) - (q and 0xFF))),
        ) <= tolerance
    }
}
