package com.pdfreader.feature.documentstructure.analysis

import com.pdfreader.core.common.model.ExtractedTextLine
import kotlin.math.abs

/** A line in reading order together with the column it belongs to (0 = full width, 1 = left, 2 = right). */
data class OrderedLine(val line: ExtractedTextLine, val columnSide: Int)

data class ReadingOrderResult(
    val lines: List<OrderedLine>,
    val split: Float?,
    val hasTwoColumns: Boolean,
)

/**
 * Resolves reading order for a page. A vertical gutter that splits narrow lines into two
 * clusters (with only few full-width lines crossing it) selects column-by-column reading:
 * full-width lines are read in place and split the page into horizontal bands, each band
 * is read left column top-to-bottom then right column top-to-bottom. Otherwise lines are
 * sorted top-to-bottom, left-to-right.
 */
object ReadingOrder {

    fun resolve(rawLines: List<ExtractedTextLine>): ReadingOrderResult {
        val lines = rawLines.filter { it.text.isNotBlank() }
        val single = lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left })).map { OrderedLine(it, 0) }
        if (lines.size < 8) return ReadingOrderResult(single, null, false)

        var bestSplit: Float? = null
        var bestScore = 0
        var split = 0.32f
        while (split <= 0.68f + 1e-4f) {
            var left = 0
            var right = 0
            var spanning = 0
            for (line in lines) {
                val b = line.bounds
                if (b.left < split - 0.03f && b.right > split + 0.03f) {
                    spanning++
                } else if (b.right <= split + 0.02f && b.width < 0.62f) {
                    left++
                } else if (b.left >= split - 0.02f && b.width < 0.62f) {
                    right++
                }
            }
            val score = if (left >= 3 && right >= 3 && spanning <= lines.size / 3) minOf(left, right) else 0
            if (score > bestScore ||
                (score == bestScore && score > 0 && bestSplit != null && abs(split - 0.5f) < abs(bestSplit - 0.5f))
            ) {
                bestScore = score
                bestSplit = split
            }
            split += 0.02f
        }
        val chosen = bestSplit ?: return ReadingOrderResult(single, null, false)

        val sorted = lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val result = ArrayList<OrderedLine>()
        val band = ArrayList<ExtractedTextLine>()
        fun flushBand() {
            if (band.isEmpty()) return
            val leftColumn = band.filter { it.bounds.centerX < chosen }.sortedBy { it.bounds.top }
            val rightColumn = band.filter { it.bounds.centerX >= chosen }.sortedBy { it.bounds.top }
            leftColumn.forEach { result.add(OrderedLine(it, 1)) }
            rightColumn.forEach { result.add(OrderedLine(it, 2)) }
            band.clear()
        }
        for (line in sorted) {
            val b = line.bounds
            val spans = b.left < chosen - 0.03f && b.right > chosen + 0.03f
            if (spans) {
                flushBand()
                result.add(OrderedLine(line, 0))
            } else {
                band.add(line)
            }
        }
        flushBand()
        return ReadingOrderResult(result, chosen, true)
    }
}
