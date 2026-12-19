package io.github.roman1197.pdfapp.core.signatures

/**
 * Turns raw touch points into a smooth polyline with centripetal-free, uniform Catmull-Rom
 * interpolation. The curve passes through every captured point, so the signature keeps its shape.
 */
object StrokeSmoothing {
    fun catmullRom(points: List<InkPoint>, samplesPerSegment: Int = 8): List<InkPoint> {
        if (points.size < 3) return points
        val out = ArrayList<InkPoint>((points.size - 1) * samplesPerSegment + 1)
        for (i in 0 until points.size - 1) {
            val p0 = points[maxOf(i - 1, 0)]
            val p1 = points[i]
            val p2 = points[i + 1]
            val p3 = points[minOf(i + 2, points.size - 1)]
            for (s in 0 until samplesPerSegment) {
                val t = s.toFloat() / samplesPerSegment
                out += InkPoint(
                    x = cr(p0.x, p1.x, p2.x, p3.x, t),
                    y = cr(p0.y, p1.y, p2.y, p3.y, t),
                    pressure = p1.pressure + (p2.pressure - p1.pressure) * t,
                    t = p1.t + ((p2.t - p1.t) * t).toLong(),
                )
            }
        }
        out += points.last()
        return out
    }

    private fun cr(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        return 0.5f * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3)
    }
}
