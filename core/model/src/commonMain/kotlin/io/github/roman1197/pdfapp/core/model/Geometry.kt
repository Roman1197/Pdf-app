package io.github.roman1197.pdfapp.core.model

import kotlin.math.max
import kotlin.math.min

/** A point in PDF user space (points, origin bottom-left, y grows up). */
data class PointPt(val x: Float, val y: Float)

/** A size in PDF points. */
data class SizePt(val width: Float, val height: Float)

/** An axis-aligned rectangle in PDF user space. Always normalized: [left] <= [right], [bottom] <= [top]. */
data class RectPt(val left: Float, val bottom: Float, val right: Float, val top: Float) {
    init {
        require(left <= right && bottom <= top) { "RectPt must be normalized: $this" }
    }

    val width: Float get() = right - left
    val height: Float get() = top - bottom

    fun intersect(other: RectPt): RectPt? {
        val l = max(left, other.left)
        val b = max(bottom, other.bottom)
        val r = min(right, other.right)
        val t = min(top, other.top)
        return if (l <= r && b <= t) RectPt(l, b, r, t) else null
    }

    companion object {
        /** Builds a normalized rect from any two opposite corners, in any order. */
        fun fromCorners(x1: Float, y1: Float, x2: Float, y2: Float) =
            RectPt(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
    }
}

/** A point on screen, in pixels, with origin at the top-left of the displayed page and y growing down. */
data class PointPx(val x: Float, val y: Float)

/** An axis-aligned rectangle on screen, in pixels, origin top-left. */
data class RectPx(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        fun fromCorners(x1: Float, y1: Float, x2: Float, y2: Float) =
            RectPx(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
    }
}

/**
 * Page rotation as a viewer applies it: clockwise, a multiple of 90 degrees.
 */
enum class Rotation(val degrees: Int) {
    R0(0), R90(90), R180(180), R270(270);

    operator fun plus(other: Rotation): Rotation = of(degrees + other.degrees)

    val swapsAxes: Boolean get() = this == R90 || this == R270

    companion object {
        /**
         * Normalizes any `/Rotate` value. Negative and large multiples of 90 wrap around
         * (-90 -> 270, 450 -> 90). The spec requires a multiple of 90; like pdf.js and
         * PDFKit we treat any other value as 0 instead of failing to open the file.
         */
        fun of(degrees: Int): Rotation {
            if (degrees % 90 != 0) return R0
            return when (((degrees % 360) + 360) % 360) {
                0 -> R0
                90 -> R90
                180 -> R180
                else -> R270
            }
        }
    }
}

/**
 * The boxes of one page as stored in the PDF.
 *
 * Real files often have a MediaBox that does not start at (0, 0) (for example `[0 -792 612 0]`
 * or scanned pages with `[20 30 632 822]`), and a CropBox that is smaller than and offset from the
 * MediaBox. The visible page is the CropBox clipped to the MediaBox; everything below is relative
 * to that visible box, never to (0, 0).
 */
data class PageBox(
    val mediaBox: RectPt,
    val cropBox: RectPt? = null,
    val rotate: Int = 0,
) {
    /** The visible region in user space: CropBox ∩ MediaBox (falls back to MediaBox). */
    val visibleBox: RectPt = cropBox?.intersect(mediaBox) ?: mediaBox

    val rotation: Rotation = Rotation.of(rotate)

    /** Page size as the viewer shows it: visible box with rotation applied. */
    val displaySize: SizePt
        get() = if (rotation.swapsAxes) SizePt(visibleBox.height, visibleBox.width)
        else SizePt(visibleBox.width, visibleBox.height)

    /** The same page with an extra clockwise rotation, as a RotatePage op produces. */
    fun rotatedBy(extraDegrees: Int): PageBox = copy(rotate = (rotation + Rotation.of(extraDegrees)).degrees)
}

/**
 * Converts between PDF user space and screen pixels for one displayed page.
 *
 * Screen space: origin at the top-left corner of the page as displayed (after `/Rotate`),
 * x right, y down, [scale] pixels per PDF point (zoom is folded into the scale).
 *
 * This is the only place in the app that knows about CropBox offsets and page rotation, so overlays,
 * hit-testing and the engines all go through it.
 */
class PageTransform(val box: PageBox, val scale: Float) {
    init {
        require(scale > 0f) { "scale must be positive" }
    }

    private val vis = box.visibleBox
    private val w = vis.width
    private val h = vis.height

    /** Displayed page size in pixels. */
    val sizePx: Pair<Float, Float>
        get() = box.displaySize.let { it.width * scale to it.height * scale }

    fun toScreen(p: PointPt): PointPx {
        // Unrotated, top-left-origin coordinates relative to the visible box.
        val u = p.x - vis.left
        val v = vis.top - p.y
        val (dx, dy) = when (box.rotation) {
            Rotation.R0 -> u to v
            Rotation.R90 -> (h - v) to u
            Rotation.R180 -> (w - u) to (h - v)
            Rotation.R270 -> v to (w - u)
        }
        return PointPx(dx * scale, dy * scale)
    }

    fun toPdf(p: PointPx): PointPt {
        val dx = p.x / scale
        val dy = p.y / scale
        val (u, v) = when (box.rotation) {
            Rotation.R0 -> dx to dy
            Rotation.R90 -> dy to (h - dx)
            Rotation.R180 -> (w - dx) to (h - dy)
            Rotation.R270 -> (w - dy) to dx
        }
        return PointPt(vis.left + u, vis.top - v)
    }

    fun toScreen(r: RectPt): RectPx {
        val a = toScreen(PointPt(r.left, r.bottom))
        val b = toScreen(PointPt(r.right, r.top))
        return RectPx.fromCorners(a.x, a.y, b.x, b.y)
    }

    fun toPdf(r: RectPx): RectPt {
        val a = toPdf(PointPx(r.left, r.top))
        val b = toPdf(PointPx(r.right, r.bottom))
        return RectPt.fromCorners(a.x, a.y, b.x, b.y)
    }

    /**
     * Counter-clockwise rotation (PDF convention, degrees) to apply in user space so that content
     * placed with [screenRotationCw] degrees clockwise on screen looks that way in a viewer.
     * A page shown rotated 90° clockwise needs its stamp drawn 90° counter-clockwise to look upright.
     */
    fun userSpaceRotationCcw(screenRotationCw: Float = 0f): Float {
        val r = box.rotation.degrees - screenRotationCw
        return ((r % 360f) + 360f) % 360f
    }
}

/** A PDF affine matrix `[a b c d e f]` (the operand order of the `cm` operator). */
data class Affine(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float) {
    fun apply(p: PointPt): PointPt = PointPt(a * p.x + c * p.y + e, b * p.x + d * p.y + f)
}

/**
 * Where a stamp (signature, image) sits on a page, in user space.
 *
 * [center] is in PDF user space. [size] is the stamp's own width and height in points as the person
 * sees it (before any rotation). [rotationCw] is the extra clockwise rotation the person gave it
 * on screen. Storing the stamp this way, rather than as a user-space rectangle, keeps it correct on
 * rotated pages and for any angle.
 */
data class StampPlacement(val center: PointPt, val size: SizePt, val rotationCw: Float = 0f) {

    /**
     * The matrix that maps the unit square (an image XObject) onto the page so that it looks
     * upright, then rotated by [rotationCw], in a viewer that applies the page's `/Rotate`.
     */
    fun imageMatrix(box: PageBox): Affine {
        val theta = PageTransform(box, 1f).userSpaceRotationCcw(rotationCw).toDouble() * kotlin.math.PI / 180.0
        val cos = kotlin.math.cos(theta).toFloat().snap()
        val sin = kotlin.math.sin(theta).toFloat().snap()
        val w = size.width
        val h = size.height
        // translate(center) * rotate(theta) * scale(w, h) * translate(-0.5, -0.5)
        val a = cos * w
        val b = sin * w
        val c = -sin * h
        val d = cos * h
        val e = center.x - 0.5f * a - 0.5f * c
        val f = center.y - 0.5f * b - 0.5f * d
        return Affine(a, b, c, d, e, f)
    }

    companion object {
        /** Builds a placement from what the overlay shows: a screen rect (unrotated stamp box) and its rotation. */
        fun fromScreen(transform: PageTransform, rect: RectPx, rotationCw: Float = 0f): StampPlacement {
            val c = transform.toPdf(PointPx((rect.left + rect.right) / 2f, (rect.top + rect.bottom) / 2f))
            return StampPlacement(c, SizePt(rect.width / transform.scale, rect.height / transform.scale), rotationCw)
        }
    }
}

private fun Float.snap(): Float = when {
    kotlin.math.abs(this) < 1e-6f -> 0f
    kotlin.math.abs(this - 1f) < 1e-6f -> 1f
    kotlin.math.abs(this + 1f) < 1e-6f -> -1f
    else -> this
}
