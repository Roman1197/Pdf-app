package io.github.roman1197.pdfapp.core.model

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GeometryTest {
    private val letter = RectPt(0f, 0f, 612f, 792f)

    private fun assertNear(expected: Float, actual: Float, what: String = "") =
        assertTrue(abs(expected - actual) < 1e-3f, "$what expected $expected but was $actual")

    private fun assertNear(expected: PointPx, actual: PointPx) {
        assertNear(expected.x, actual.x, "x"); assertNear(expected.y, actual.y, "y")
    }

    private fun assertNear(expected: PointPt, actual: PointPt) {
        assertNear(expected.x, actual.x, "x"); assertNear(expected.y, actual.y, "y")
    }

    @Test
    fun rotateValuesAreNormalized() {
        assertEquals(Rotation.R270, Rotation.of(-90))
        assertEquals(Rotation.R90, Rotation.of(450))
        assertEquals(Rotation.R0, Rotation.of(720))
        assertEquals(Rotation.R180, Rotation.of(-180))
        assertEquals(Rotation.R0, Rotation.of(45), "invalid /Rotate is treated as 0")
    }

    @Test
    fun visibleBoxIsCropBoxClippedToMediaBox() {
        val box = PageBox(mediaBox = RectPt(0f, 0f, 600f, 800f), cropBox = RectPt(50f, -20f, 700f, 700f))
        assertEquals(RectPt(50f, 0f, 600f, 700f), box.visibleBox)
        assertEquals(PageBox(letter, cropBox = RectPt(1000f, 1000f, 1100f, 1100f)).visibleBox, letter,
            "crop box outside the media box falls back to the media box")
    }

    @Test
    fun plainPageCorners() {
        val t = PageTransform(PageBox(letter), scale = 2f)
        assertNear(PointPx(0f, 0f), t.toScreen(PointPt(0f, 792f)))       // top-left
        assertNear(PointPx(1224f, 1584f), t.toScreen(PointPt(612f, 0f))) // bottom-right
    }

    @Test
    fun offsetMediaBoxIsHonoured() {
        // Some generators write MediaBox [0 -792 612 0] or shift it for scans.
        val box = PageBox(mediaBox = RectPt(20f, 30f, 632f, 822f))
        val t = PageTransform(box, 1f)
        assertNear(PointPx(0f, 0f), t.toScreen(PointPt(20f, 822f)))
        assertNear(PointPx(612f, 792f), t.toScreen(PointPt(632f, 30f)))
        val neg = PageTransform(PageBox(RectPt(0f, -792f, 612f, 0f)), 1f)
        assertNear(PointPx(0f, 0f), neg.toScreen(PointPt(0f, 0f)))
        assertNear(PointPx(0f, 792f), neg.toScreen(PointPt(0f, -792f)))
    }

    @Test
    fun offsetCropBoxIsTheOrigin() {
        val box = PageBox(mediaBox = letter, cropBox = RectPt(100f, 200f, 400f, 600f))
        val t = PageTransform(box, 1f)
        assertEquals(300f to 400f, t.sizePx)
        assertNear(PointPx(0f, 0f), t.toScreen(PointPt(100f, 600f)))
        assertNear(PointPx(300f, 400f), t.toScreen(PointPt(400f, 200f)))
    }

    @Test
    fun rotationMovesCornersClockwise() {
        // Visible box 300 wide, 400 tall, offset; top-left corner of the unrotated page is (100, 600).
        val base = PageBox(mediaBox = letter, cropBox = RectPt(100f, 200f, 400f, 600f))
        val topLeft = PointPt(100f, 600f)
        val bottomLeft = PointPt(100f, 200f)

        val r90 = PageTransform(base.copy(rotate = 90), 1f)
        assertEquals(400f to 300f, r90.sizePx)
        assertNear(PointPx(400f, 0f), r90.toScreen(topLeft))   // top-left goes to top-right
        assertNear(PointPx(0f, 0f), r90.toScreen(bottomLeft))  // bottom-left goes to top-left

        val r180 = PageTransform(base.copy(rotate = 180), 1f)
        assertNear(PointPx(300f, 400f), r180.toScreen(topLeft))

        val r270 = PageTransform(base.copy(rotate = -90), 1f)
        assertEquals(400f to 300f, r270.sizePx)
        assertNear(PointPx(0f, 300f), r270.toScreen(topLeft))  // top-left goes to bottom-left
    }

    @Test
    fun roundTripForEveryRotationAndOffset() {
        val boxes = listOf(
            PageBox(letter),
            PageBox(RectPt(20f, 30f, 632f, 822f)),
            PageBox(letter, RectPt(36f, 48f, 500f, 700f)),
            PageBox(RectPt(0f, -792f, 612f, 0f), RectPt(10f, -700f, 600f, -10f)),
        )
        for (box in boxes) for (rot in listOf(0, 90, 180, 270, -90, 450)) for (scale in listOf(0.5f, 1f, 3.25f)) {
            val t = PageTransform(box.copy(rotate = rot), scale)
            val vis = box.visibleBox
            val p = PointPt(vis.left + vis.width * 0.3f, vis.bottom + vis.height * 0.8f)
            assertNear(p, t.toPdf(t.toScreen(p)))
            val px = PointPx(17f, 42f)
            assertNear(px, t.toScreen(t.toPdf(px)))
            val r = RectPt(vis.left + 10f, vis.bottom + 20f, vis.left + 60f, vis.bottom + 50f)
            val back = t.toPdf(t.toScreen(r))
            assertNear(r.left, back.left); assertNear(r.bottom, back.bottom)
            assertNear(r.right, back.right); assertNear(r.top, back.top)
        }
    }

    @Test
    fun stampOnRotatedPageIsCounterRotated() {
        val box = PageBox(letter, rotate = 90)
        assertEquals(90f, PageTransform(box, 1f).userSpaceRotationCcw())
        assertEquals(0f, PageTransform(PageBox(letter), 1f).userSpaceRotationCcw())
        assertEquals(350f, PageTransform(PageBox(letter), 1f).userSpaceRotationCcw(screenRotationCw = 10f))

        // A 100x50 stamp centred at (300, 400) on a page shown rotated 90° clockwise:
        // in user space its long side must run vertically.
        val m = StampPlacement(PointPt(300f, 400f), SizePt(100f, 50f)).imageMatrix(box)
        val corners = listOf(PointPt(0f, 0f), PointPt(1f, 0f), PointPt(0f, 1f), PointPt(1f, 1f)).map(m::apply)
        assertNear(50f, corners.maxOf { it.x } - corners.minOf { it.x }, "width in user space")
        assertNear(100f, corners.maxOf { it.y } - corners.minOf { it.y }, "height in user space")
        // The image's left edge (x = 0) must appear on the left on screen.
        val t = PageTransform(box, 1f)
        val leftMid = t.toScreen(m.apply(PointPt(0f, 0.5f)))
        val rightMid = t.toScreen(m.apply(PointPt(1f, 0.5f)))
        assertTrue(leftMid.x < rightMid.x, "image left edge shows left of its right edge")
        assertNear(leftMid.y, rightMid.y, "image is level on screen")
        // and its top (y = 1) above its bottom.
        assertTrue(t.toScreen(m.apply(PointPt(0.5f, 1f))).y < t.toScreen(m.apply(PointPt(0.5f, 0f))).y)
    }

    @Test
    fun stampFromScreenRoundTrips() {
        for (rot in listOf(0, 90, 180, 270)) {
            val box = PageBox(letter, RectPt(30f, 40f, 580f, 760f), rotate = rot)
            val t = PageTransform(box, 2f)
            val screenRect = RectPx(100f, 200f, 300f, 260f)
            val placement = StampPlacement.fromScreen(t, screenRect)
            assertNear(100f, placement.size.width); assertNear(30f, placement.size.height)
            val m = placement.imageMatrix(box)
            val tl = t.toScreen(m.apply(PointPt(0f, 1f)))
            val br = t.toScreen(m.apply(PointPt(1f, 0f)))
            assertNear(PointPx(100f, 200f), tl)
            assertNear(PointPx(300f, 260f), br)
        }
    }
}
