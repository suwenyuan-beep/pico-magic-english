package com.echoloci.spatial.text3d

import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Extracts closed 2D glyph outlines and nested hole contours from Android text paths using
 * [Paint.getTextPath] and [PathMeasure].
 */
object GlyphOutlineExtractor {

    private data class ContourMeta(
        val points: List<Point2D>,
        val absArea: Float,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float,
    )

    /**
     * Extracts 2D polygons with holes for [text] rendered at [textSizePx] with [typeface].
     * Returns an empty list for empty or whitespace-only strings.
     */
    fun extractPolygons(
        text: String,
        textSizePx: Float = 96f,
        typeface: Typeface = Typeface.DEFAULT_BOLD,
        flatnessPx: Float = 1.6f,
    ): List<PolygonWithHoles> {
        if (text.isBlank() || !textSizePx.isFinite() || textSizePx <= 0f) {
            return emptyList()
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = textSizePx
            this.typeface = typeface
            style = Paint.Style.FILL
        }

        val path = Path()
        paint.getTextPath(text, 0, text.length, 0f, 0f, path)
        if (path.isEmpty) {
            return emptyList()
        }

        val contours = samplePathContours(path, flatnessPx)
        if (contours.isEmpty()) {
            return emptyList()
        }

        return groupContoursWithHoles(contours)
    }

    private fun samplePathContours(path: Path, flatnessPx: Float): List<ContourMeta> {
        val result = ArrayList<ContourMeta>()
        val pathMeasure = PathMeasure(path, false)
        val singleContour = Path()
        val approxError = if (flatnessPx > 2.0f) {
            (flatnessPx * 0.42f).coerceIn(0.85f, 1.8f)
        } else {
            (flatnessPx * 0.18f).coerceIn(0.18f, 0.45f)
        }

        do {
            val length = pathMeasure.length
            if (!length.isFinite() || length <= 1.0f) continue

            singleContour.reset()
            if (!pathMeasure.getSegment(0f, length, singleContour, true)) continue
            singleContour.close()

            val approx = singleContour.approximate(approxError)
            if (approx.size < 9) continue

            val rawPoints = ArrayList<Point2D>((approx.size / 3).coerceAtMost(512))
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY

            var i = 0
            while (i + 2 < approx.size) {
                val x = approx[i + 1]
                val y = approx[i + 2]
                i += 3
                if (!x.isFinite() || !y.isFinite()) continue
                if (rawPoints.isNotEmpty()) {
                    val prev = rawPoints[rawPoints.size - 1]
                    val dx = x - prev.x
                    val dy = y - prev.y
                    if (dx * dx + dy * dy < 0.04f) continue
                }
                rawPoints.add(Point2D(x, y))
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            if (rawPoints.size >= 2) {
                val first = rawPoints[0]
                val last = rawPoints[rawPoints.size - 1]
                val dx = first.x - last.x
                val dy = first.y - last.y
                if (dx * dx + dy * dy < 0.04f) {
                    rawPoints.removeAt(rawPoints.size - 1)
                }
            }

            if (rawPoints.size < 3) continue
            val area = abs(EarcutTriangulator.signedArea(rawPoints))
            if (area <= 0.5f) continue

            result.add(
                ContourMeta(
                    points = rawPoints,
                    absArea = area,
                    minX = minX,
                    maxX = maxX,
                    minY = minY,
                    maxY = maxY,
                ),
            )
        } while (pathMeasure.nextContour())

        return result
    }

    private fun groupContoursWithHoles(contours: List<ContourMeta>): List<PolygonWithHoles> {
        val n = contours.size
        val enclosingParents = Array(n) { ArrayList<Int>() }

        for (i in 0 until n) {
            val child = contours[i]
            for (j in 0 until n) {
                if (i == j) continue
                val parent = contours[j]
                if (isContourEnclosedBy(child, parent)) {
                    enclosingParents[i].add(j)
                }
            }
        }

        val depths = IntArray(n) { enclosingParents[it].size }
        val holesByOuter = HashMap<Int, MutableList<List<Point2D>>>()
        val outerIndices = ArrayList<Int>()

        for (i in 0 until n) {
            if (depths[i] % 2 == 0) {
                outerIndices.add(i)
                holesByOuter[i] = ArrayList()
            }
        }

        for (i in 0 until n) {
            if (depths[i] % 2 == 1) {
                val parentIdx = enclosingParents[i]
                    .filter { depths[it] % 2 == 0 }
                    .minByOrNull { contours[it].absArea }
                if (parentIdx != null) {
                    holesByOuter[parentIdx]?.add(contours[i].points)
                }
            }
        }

        return outerIndices.map { outerIdx ->
            PolygonWithHoles(
                outer = contours[outerIdx].points,
                holes = holesByOuter[outerIdx].orEmpty(),
            )
        }
    }

    private fun isContourEnclosedBy(child: ContourMeta, parent: ContourMeta): Boolean {
        if (child.absArea >= parent.absArea * 0.999f) return false
        if (child.minX < parent.minX - 0.5f ||
            child.maxX > parent.maxX + 0.5f ||
            child.minY < parent.minY - 0.5f ||
            child.maxY > parent.maxY + 0.5f
        ) {
            return false
        }

        val pts = child.points
        val count = pts.size
        if (count < 3) return false

        val s0 = pts[0]
        val s1 = pts[count / 3]
        val s2 = pts[(2 * count) / 3]

        var insideHits = 0
        if (EarcutTriangulator.pointInPolygon(s0, parent.points)) insideHits++
        if (EarcutTriangulator.pointInPolygon(s1, parent.points)) insideHits++
        if (EarcutTriangulator.pointInPolygon(s2, parent.points)) insideHits++
        return insideHits >= 2
    }
}

/**
 * Top-level convenience delegate for [GlyphOutlineExtractor.extractPolygons].
 */
fun extractPolygons(
    text: String,
    textSizePx: Float = 96f,
    typeface: Typeface = Typeface.DEFAULT_BOLD,
    flatnessPx: Float = 1.6f,
): List<PolygonWithHoles> = GlyphOutlineExtractor.extractPolygons(
    text = text,
    textSizePx = textSizePx,
    typeface = typeface,
    flatnessPx = flatnessPx,
)
