package com.echoloci.spatial.text3d

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 2D vertex in glyph or polygon contour space.
 */
data class Point2D(
    val x: Float,
    val y: Float,
)

/**
 * Closed outer polygon contour with zero or more interior hole contours.
 */
data class PolygonWithHoles(
    val outer: List<Point2D>,
    val holes: List<List<Point2D>> = emptyList(),
)

/**
 * Pure Kotlin ear-clipping triangulator supporting concave outlines, duplicate/collinear vertex
 * cleanup, winding normalization (CCW outer, CW holes), and mutually-visible bridge cutting for
 * arbitrary holes (e.g. glyphs like `O`, `A`, `B`, `8`, `あ`, `日`, `回`).
 */
object EarcutTriangulator {

    private const val MAX_SPLIT_DEPTH = 32

    private class Node(
        val idx: Int,
        val x: Double,
        val y: Double,
    ) {
        var prev: Node = this
        var next: Node = this
    }

    private data class HoleEntry(
        val holeStart: Node,
        val maxXNode: Node,
    )

    /**
     * Computes the signed shoelace area of a closed 2D ring.
     * Positive in Y-up coordinates indicates counter-clockwise (CCW) winding;
     * negative indicates clockwise (CW) winding.
     */
    fun signedArea(ring: List<Point2D>): Float {
        if (ring.size < 3) return 0f
        var area2 = 0.0
        val n = ring.size
        var j = n - 1
        for (i in 0 until n) {
            val a = ring[j]
            val b = ring[i]
            area2 += a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble()
            j = i
        }
        return (area2 * 0.5).toFloat()
    }

    /**
     * Even-odd ray-casting point-in-polygon check.
     */
    fun pointInPolygon(point: Point2D, ring: List<Point2D>): Boolean {
        if (ring.size < 3) return false
        val px = point.x.toDouble()
        val py = point.y.toDouble()
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val xi = ring[i].x.toDouble()
            val yi = ring[i].y.toDouble()
            val xj = ring[j].x.toDouble()
            val yj = ring[j].y.toDouble()
            val crossesY = (yi > py) != (yj > py)
            if (crossesY) {
                val intersectX = (xj - xi) * (py - yi) / (yj - yi) + xi
                if (px < intersectX) {
                    inside = !inside
                }
            }
            j = i
        }
        return inside
    }

    /**
     * Deduplicates consecutive/closing points, drops collinear vertices within relative scale
     * tolerance, and enforces [desiredCcw] winding.
     */
    fun cleanRing(ring: List<Point2D>, desiredCcw: Boolean): List<Point2D> {
        if (ring.size < 3) return emptyList()
        val diag = boundingDiagonal(ring)
        if (diag <= 1e-9) return emptyList()

        val areaSign = signedArea(ring)
        if (abs(areaSign) <= 1e-12f) return emptyList()

        val ordered = if ((areaSign > 0f) == desiredCcw) ring else ring.asReversed()
        val head = buildRingNodes(ordered, indexOffset = 0, forward = true) ?: return emptyList()
        val filtered = filterPoints(head, end = null, collinearDistSqEps = (diag * 1e-5) * (diag * 1e-5))
            ?: return emptyList()

        val result = ArrayList<Point2D>()
        var cur = filtered
        var guard = 0
        do {
            result.add(Point2D(cur.x.toFloat(), cur.y.toFloat()))
            cur = cur.next
            guard++
        } while (cur !== filtered && guard <= ring.size + 4)

        return if (result.size >= 3 && abs(signedArea(result)) > 1e-12f) result else emptyList()
    }

    /**
     * Returns a sanitized copy with CCW outer ring, CW non-degenerate holes, and deduplicated
     * non-collinear vertices.
     */
    fun sanitizePolygon(polygon: PolygonWithHoles): PolygonWithHoles {
        val cleanOuter = cleanRing(polygon.outer, desiredCcw = true)
        if (cleanOuter.size < 3) return PolygonWithHoles(emptyList(), emptyList())
        val cleanHoles = polygon.holes.mapNotNull { hole ->
            val cleaned = cleanRing(hole, desiredCcw = false)
            if (cleaned.size >= 3) cleaned else null
        }
        return PolygonWithHoles(cleanOuter, cleanHoles)
    }

    /**
     * Triangulates [polygon] (concave outer outline + zero or more holes) and returns flat triangle
     * vertex indices referencing the combined vertex list `polygon.outer + polygon.holes.flatten()`.
     * Every emitted triangle has counter-clockwise winding in 2D space.
     * Malformed or self-intersecting contours are guarded so this method never throws or loops.
     */
    fun triangulate(polygon: PolygonWithHoles): List<Int> {
        if (polygon.outer.size < 3) return emptyList()
        val diag = boundingDiagonal(polygon.outer)
        if (diag <= 1e-9) return emptyList()
        val collinearDistSqEps = (diag * 1e-5) * (diag * 1e-5)

        val outerArea = signedArea(polygon.outer)
        if (abs(outerArea) <= 1e-12f) return emptyList()

        var outerNode = buildRingNodes(
            ring = polygon.outer,
            indexOffset = 0,
            forward = outerArea > 0f,
        ) ?: return emptyList()
        outerNode = filterPoints(outerNode, end = null, collinearDistSqEps = collinearDistSqEps)
            ?: return emptyList()
        if (countNodes(outerNode) < 3) return emptyList()

        if (polygon.holes.isNotEmpty()) {
            var offset = polygon.outer.size
            val holeEntries = ArrayList<HoleEntry>(polygon.holes.size)
            for (hole in polygon.holes) {
                val holeSize = hole.size
                if (holeSize >= 3) {
                    val holeArea = signedArea(hole)
                    if (abs(holeArea) > 1e-12f) {
                        val rawHole = buildRingNodes(
                            ring = hole,
                            indexOffset = offset,
                            forward = holeArea < 0f,
                        )
                        val cleanHole = filterPoints(
                            start = rawHole,
                            end = null,
                            collinearDistSqEps = collinearDistSqEps,
                        )
                        if (cleanHole != null && countNodes(cleanHole) >= 3) {
                            holeEntries.add(
                                HoleEntry(
                                    holeStart = cleanHole,
                                    maxXNode = findRightmostVertex(cleanHole),
                                ),
                            )
                        }
                    }
                }
                offset += holeSize
            }

            // Process holes right-to-left by max-x vertex so +X rays never cross unprocessed holes.
            holeEntries.sortWith { a, b ->
                val cmpX = b.maxXNode.x.compareTo(a.maxXNode.x)
                if (cmpX != 0) cmpX else b.maxXNode.y.compareTo(a.maxXNode.y)
            }

            for (entry in holeEntries) {
                val bridgeOuter = findHoleBridge(entry.maxXNode, outerNode)
                if (bridgeOuter != null) {
                    splitPolygon(bridgeOuter, entry.maxXNode)
                    outerNode = bridgeOuter
                }
            }
        }

        val triangles = ArrayList<Int>(max(12, countNodes(outerNode) * 3))
        earcutLinked(
            startNode = outerNode,
            triangles = triangles,
            diag = diag,
            pass = 0,
            depth = 0,
        )
        return triangles
    }

    private fun boundingDiagonal(ring: List<Point2D>): Double {
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (p in ring) {
            val px = p.x.toDouble()
            val py = p.y.toDouble()
            if (!px.isFinite() || !py.isFinite()) return 0.0
            if (px < minX) minX = px
            if (px > maxX) maxX = px
            if (py < minY) minY = py
            if (py > maxY) maxY = py
        }
        return hypot(maxX - minX, maxY - minY)
    }

    private fun buildRingNodes(
        ring: List<Point2D>,
        indexOffset: Int,
        forward: Boolean,
    ): Node? {
        if (ring.isEmpty()) return null
        var last: Node? = null
        val range: IntProgression = if (forward) ring.indices else (ring.size - 1 downTo 0)
        for (i in range) {
            val pt = ring[i]
            val px = pt.x.toDouble()
            val py = pt.y.toDouble()
            if (!px.isFinite() || !py.isFinite()) continue
            val node = Node(indexOffset + i, px, py)
            if (last == null) {
                node.prev = node
                node.next = node
                last = node
            } else {
                node.next = last.next
                node.prev = last
                last.next.prev = node
                last.next = node
                last = node
            }
        }
        return last?.next
    }

    private fun removeNode(p: Node) {
        p.next.prev = p.prev
        p.prev.next = p.next
    }

    private fun countNodes(start: Node?): Int {
        val head = start ?: return 0
        var count = 0
        var cur: Node = head
        do {
            count++
            cur = cur.next
            if (count > 200_000) break
        } while (cur !== head)
        return count
    }

    private fun filterPoints(
        start: Node?,
        end: Node?,
        collinearDistSqEps: Double,
    ): Node? {
        val head = start ?: return null
        var p: Node = head
        var limitEnd: Node = end ?: head
        var again: Boolean
        var guard = 0
        do {
            again = false
            if (p.next === p || p.prev === p.next) return null
            val sameAsNext = equals(p, p.next)
            val area2 = area(p.prev, p, p.next)
            val baseLenSq = distSq(p.prev, p.next)
            val isCollinear = if (baseLenSq > 1e-18) {
                (area2 * area2) <= collinearDistSqEps * baseLenSq
            } else {
                true
            }
            if (sameAsNext || isCollinear) {
                removeNode(p)
                p = p.next
                limitEnd = p
                if (p === p.next) break
                again = true
            } else {
                p = p.next
            }
            guard++
        } while ((again || p !== limitEnd) && guard < 100_000)
        return if (p.next === p || p.prev === p.next) null else limitEnd
    }

    private fun findRightmostVertex(holeStart: Node): Node {
        var best = holeStart
        var cur = holeStart.next
        while (cur !== holeStart) {
            if (cur.x > best.x || (cur.x == best.x && cur.y > best.y)) {
                best = cur
            }
            cur = cur.next
        }
        return best
    }

    /**
     * Eberly's mutually-visible vertex search: casts a +X ray from [m] to find the closest
     * outer-ring intersection, selects the candidate endpoint, and scans triangle (M, I, P)
     * for any closer obstructing vertex in the angular wedge.
     */
    private fun findHoleBridge(m: Node, outerNode: Node): Node? {
        val mx = m.x
        val my = m.y
        var hx = Double.POSITIVE_INFINITY
        var candidate: Node? = null

        var q = outerNode
        do {
            val a = q
            val b = q.next
            if ((my <= a.y && my >= b.y) || (my <= b.y && my >= a.y)) {
                if (a.y != b.y) {
                    val ix = a.x + (my - a.y) * (b.x - a.x) / (b.y - a.y)
                    if (ix >= mx - 1e-9 && ix < hx) {
                        hx = ix
                        candidate = when {
                            abs(my - a.y) <= 1e-9 && a.x >= mx - 1e-9 -> a
                            abs(my - b.y) <= 1e-9 && b.x >= mx - 1e-9 -> b
                            a.x > b.x -> a
                            else -> b
                        }
                    }
                } else if (abs(a.y - my) <= 1e-9) {
                    val minX = min(a.x, b.x)
                    if (minX >= mx - 1e-9 && minX < hx) {
                        hx = minX
                        candidate = if (a.x <= b.x) a else b
                    }
                }
            }
            q = q.next
        } while (q !== outerNode)

        var stop = candidate ?: return null
        val px = stop.x
        val py = stop.y
        val ix = hx

        // If I != P, verify no outer vertex lies inside triangle (M, I, P) obstructing M -> P.
        if (abs(px - ix) > 1e-9 || abs(py - my) > 1e-9) {
            var bestTan = Double.POSITIVE_INFINITY
            var bestDistSq = Double.POSITIVE_INFINITY
            var cur = outerNode
            do {
                if (cur !== stop &&
                    (cur.x != mx || cur.y != my) &&
                    (cur.x != px || cur.y != py) &&
                    cur.x >= mx - 1e-9 &&
                    pointInTriangleUnoriented(mx, my, ix, my, px, py, cur.x, cur.y) &&
                    locallyInside(cur, m)
                ) {
                    val dx = cur.x - mx
                    val dy = abs(cur.y - my)
                    val tan = if (dx > 1e-12) dy / dx else Double.POSITIVE_INFINITY
                    val dSq = dx * dx + dy * dy
                    if (tan < bestTan - 1e-12 || (abs(tan - bestTan) <= 1e-12 && dSq < bestDistSq)) {
                        bestTan = tan
                        bestDistSq = dSq
                        stop = cur
                    }
                }
                cur = cur.next
            } while (cur !== outerNode)
        }

        // If multiple bridge twins share coordinates with stop, select the copy whose sector faces m.
        if (!locallyInside(stop, m)) {
            var scan = stop.next
            while (scan !== stop) {
                if (scan.x == stop.x && scan.y == stop.y && locallyInside(scan, m)) {
                    stop = scan
                    break
                }
                scan = scan.next
            }
        }

        return stop
    }

    /**
     * Splices a CW hole node [b] into a CCW outer node [a] using a zero-width bridge pair.
     * Preserves original vertex indices on duplicate bridge nodes.
     */
    private fun splitPolygon(a: Node, b: Node): Node {
        val a2 = Node(a.idx, a.x, a.y)
        val b2 = Node(b.idx, b.x, b.y)
        val an = a.next
        val bp = b.prev

        a.next = b
        b.prev = a

        a2.next = an
        an.prev = a2

        b2.next = a2
        a2.prev = b2

        bp.next = b2
        b2.prev = bp

        return a2
    }

    private fun earcutLinked(
        startNode: Node?,
        triangles: MutableList<Int>,
        diag: Double,
        pass: Int,
        depth: Int,
    ) {
        if (startNode == null || depth > MAX_SPLIT_DEPTH) return

        var ear: Node = startNode
        var stop: Node = startNode
        val initialSize = countNodes(startNode)
        if (initialSize < 3) return
        var steps = 0
        val maxSteps = max(128, initialSize * initialSize + 64)

        while (ear.prev !== ear.next && steps < maxSteps) {
            steps++
            val prev = ear.prev
            val next = ear.next

            if (isEar(ear)) {
                triangles.add(prev.idx)
                triangles.add(ear.idx)
                triangles.add(next.idx)

                removeNode(ear)
                ear = next.next
                stop = next.next
                continue
            }

            ear = next
            if (ear === stop) {
                when (pass) {
                    0 -> {
                        val cleaned = filterPoints(
                            start = ear,
                            end = null,
                            collinearDistSqEps = (diag * 1e-8) * (diag * 1e-8),
                        )
                        earcutLinked(cleaned, triangles, diag, pass = 1, depth = depth)
                    }
                    1 -> {
                        val cured = cureLocalIntersections(ear, triangles)
                        earcutLinked(cured, triangles, diag, pass = 2, depth = depth)
                    }
                    2 -> {
                        splitEarcut(ear, triangles, diag, depth + 1)
                    }
                }
                return
            }
        }
    }

    private fun isEar(ear: Node): Boolean {
        val a = ear.prev
        val b = ear
        val c = ear.next
        if (area(a, b, c) <= 0.0) return false

        var p = c.next
        while (p !== a) {
            if ((p.x != a.x || p.y != a.y) &&
                (p.x != b.x || p.y != b.y) &&
                (p.x != c.x || p.y != c.y) &&
                pointInTriangleCCW(a, b, c, p) &&
                area(p.prev, p, p.next) <= 0.0
            ) {
                return false
            }
            p = p.next
        }
        return true
    }

    private fun cureLocalIntersections(start: Node, triangles: MutableList<Int>): Node? {
        var p = start
        var curStart = start
        var guard = 0
        do {
            val a = p.prev
            val b = p.next.next
            if (a !== b &&
                !equals(a, b) &&
                intersects(a, p, p.next, b) &&
                locallyInside(a, b) &&
                locallyInside(b, a)
            ) {
                triangles.add(a.idx)
                triangles.add(p.idx)
                triangles.add(b.idx)

                removeNode(p)
                removeNode(p.next)
                curStart = b
                p = b
            }
            p = p.next
            guard++
        } while (p !== curStart && guard < 10_000)

        return filterPoints(curStart, end = null, collinearDistSqEps = 0.0)
    }

    private fun splitEarcut(
        start: Node,
        triangles: MutableList<Int>,
        diag: Double,
        depth: Int,
    ) {
        if (depth > MAX_SPLIT_DEPTH) return
        var a = start
        do {
            var b = a.next.next
            while (b !== a.prev) {
                if (!equals(a, b) && isValidDiagonal(a, b)) {
                    val c = splitPolygon(a, b)
                    val aFiltered = filterPoints(a, a.next, collinearDistSqEps = 0.0)
                    val cFiltered = filterPoints(c, c.next, collinearDistSqEps = 0.0)
                    earcutLinked(aFiltered, triangles, diag, pass = 0, depth = depth)
                    earcutLinked(cFiltered, triangles, diag, pass = 0, depth = depth)
                    return
                }
                b = b.next
            }
            a = a.next
        } while (a !== start)
    }

    private fun isValidDiagonal(a: Node, b: Node): Boolean {
        return a.next.idx != b.idx &&
            a.prev.idx != b.idx &&
            !intersectsPolygon(a, b) &&
            locallyInside(a, b) &&
            locallyInside(b, a) &&
            middleInside(a, b)
    }

    private fun intersectsPolygon(a: Node, b: Node): Boolean {
        var p = a
        do {
            if (p.idx != a.idx &&
                p.next.idx != a.idx &&
                p.idx != b.idx &&
                p.next.idx != b.idx &&
                intersects(p, p.next, a, b)
            ) {
                return true
            }
            p = p.next
        } while (p !== a)
        return false
    }

    /**
     * Checks if segment a -> b starts inside the interior angular sector of vertex [a]
     * for a CCW ring (solid on left).
     */
    private fun locallyInside(a: Node, b: Node): Boolean {
        return if (area(a.prev, a, a.next) < 0.0) {
            area(a.prev, a, b) >= 0.0 || area(a, a.next, b) >= 0.0
        } else {
            area(a.prev, a, b) >= 0.0 && area(a, a.next, b) >= 0.0
        }
    }

    private fun middleInside(a: Node, b: Node): Boolean {
        var p = a
        var inside = false
        val px = (a.x + b.x) * 0.5
        val py = (a.y + b.y) * 0.5
        do {
            if (((p.y > py) != (p.next.y > py)) &&
                p.next.y != p.y &&
                px < (p.next.x - p.x) * (py - p.y) / (p.next.y - p.y) + p.x
            ) {
                inside = !inside
            }
            p = p.next
        } while (p !== a)
        return inside
    }

    private fun pointInTriangleCCW(a: Node, b: Node, c: Node, p: Node): Boolean {
        return (c.x - p.x) * (a.y - p.y) - (a.x - p.x) * (c.y - p.y) >= 0.0 &&
            (a.x - p.x) * (b.y - p.y) - (b.x - p.x) * (a.y - p.y) >= 0.0 &&
            (b.x - p.x) * (c.y - p.y) - (c.x - p.x) * (b.y - p.y) >= 0.0
    }

    private fun pointInTriangleUnoriented(
        ax: Double,
        ay: Double,
        bx: Double,
        by: Double,
        cx: Double,
        cy: Double,
        px: Double,
        py: Double,
    ): Boolean {
        val c1 = (bx - ax) * (py - ay) - (by - ay) * (px - ax)
        val c2 = (cx - bx) * (py - by) - (cy - by) * (px - bx)
        val c3 = (ax - cx) * (py - cy) - (ay - cy) * (px - cx)
        val hasNeg = c1 < 0.0 || c2 < 0.0 || c3 < 0.0
        val hasPos = c1 > 0.0 || c2 > 0.0 || c3 > 0.0
        return !(hasNeg && hasPos)
    }

    private fun area(p: Node, q: Node, r: Node): Double {
        return (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
    }

    private fun distSq(a: Node, b: Node): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        return dx * dx + dy * dy
    }

    private fun equals(a: Node, b: Node): Boolean {
        return abs(a.x - b.x) <= 1e-12 && abs(a.y - b.y) <= 1e-12
    }

    private fun sign(value: Double): Int = when {
        value > 0.0 -> 1
        value < 0.0 -> -1
        else -> 0
    }

    private fun onSegment(p: Node, q: Node, r: Node): Boolean {
        return q.x <= max(p.x, r.x) + 1e-9 &&
            q.x >= min(p.x, r.x) - 1e-9 &&
            q.y <= max(p.y, r.y) + 1e-9 &&
            q.y >= min(p.y, r.y) - 1e-9
    }

    private fun intersects(p1: Node, q1: Node, p2: Node, q2: Node): Boolean {
        val o1 = sign(area(p1, q1, p2))
        val o2 = sign(area(p1, q1, q2))
        val o3 = sign(area(p2, q2, p1))
        val o4 = sign(area(p2, q2, q1))
        if (o1 != o2 && o3 != o4) return true
        if (o1 == 0 && onSegment(p1, p2, q1)) return true
        if (o2 == 0 && onSegment(p1, q2, q1)) return true
        if (o3 == 0 && onSegment(p2, p1, q2)) return true
        if (o4 == 0 && onSegment(p2, q1, q2)) return true
        return false
    }
}
