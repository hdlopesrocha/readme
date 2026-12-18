package com.pdfreader.core.common.model

/**
 * A rectangle in page coordinates. For stored blocks, annotations and render requests the
 * coordinates are normalised to the range [0, 1] relative to the displayed page size
 * (x' = x / pageWidth, y' = y / pageHeight), which makes them independent of zoom,
 * density and orientation.
 */
data class PageRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun clamp01(): PageRect = PageRect(
        left.coerceIn(0f, 1f),
        top.coerceIn(0f, 1f),
        right.coerceIn(0f, 1f),
        bottom.coerceIn(0f, 1f),
    )

    fun union(other: PageRect): PageRect = PageRect(
        minOf(left, other.left),
        minOf(top, other.top),
        maxOf(right, other.right),
        maxOf(bottom, other.bottom),
    )

    fun intersects(other: PageRect): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top

    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom

    fun isEmpty(): Boolean = width <= 0f || height <= 0f

    companion object {
        val FULL = PageRect(0f, 0f, 1f, 1f)
        val EMPTY = PageRect(0f, 0f, 0f, 0f)

        /** Builds a normalised rectangle from absolute pixel coordinates. */
        fun fromPixels(left: Float, top: Float, right: Float, bottom: Float, width: Float, height: Float): PageRect {
            if (width <= 0f || height <= 0f) return EMPTY
            return PageRect(left / width, top / height, right / width, bottom / height).clamp01()
        }
    }
}

/** Encodes a list of rectangles as "l,t,r,b;l,t,r,b" for Room persistence. */
object RectCodec {
    fun encode(rects: List<PageRect>): String =
        rects.joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom}" }

    fun decode(value: String): List<PageRect> {
        if (value.isBlank()) return emptyList()
        return value.split(';').mapNotNull { part ->
            val f = part.split(',')
            if (f.size != 4) return@mapNotNull null
            val l = f[0].toFloatOrNull() ?: return@mapNotNull null
            val t = f[1].toFloatOrNull() ?: return@mapNotNull null
            val r = f[2].toFloatOrNull() ?: return@mapNotNull null
            val b = f[3].toFloatOrNull() ?: return@mapNotNull null
            PageRect(l, t, r, b)
        }
    }
}

/** Normalised point used for note pins. */
data class PagePoint(val x: Float, val y: Float)
