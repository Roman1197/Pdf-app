package io.github.roman1197.pdfapp.ui.signatures

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import io.github.roman1197.pdfapp.core.signatures.HandwritingFonts
import io.github.roman1197.pdfapp.core.signatures.HandwritingStyle
import io.github.roman1197.pdfapp.core.signatures.InkPoint
import io.github.roman1197.pdfapp.core.signatures.Signature
import io.github.roman1197.pdfapp.core.signatures.SignatureContent
import io.github.roman1197.pdfapp.core.signatures.StrokeSmoothing
import io.github.roman1197.pdfapp.core.signatures.bounds
import io.github.roman1197.pdfapp.platform.PlatformServices
import io.github.roman1197.pdfapp.resources.Res
import io.github.roman1197.pdfapp.resources.amatic_sc_bold
import io.github.roman1197.pdfapp.resources.caveat
import io.github.roman1197.pdfapp.resources.gveret_levin
import io.github.roman1197.pdfapp.resources.marck_script
import org.jetbrains.compose.resources.Font
import kotlin.math.max
import kotlin.math.roundToInt

val InkBlack = 0xFF111111
val InkBlue = 0xFF1E3A8A

/** Font families for the bundled handwriting files, by resource name. */
@Composable
fun rememberHandwritingFamilies(): Map<String, FontFamily> {
    val amatic = FontFamily(Font(Res.font.amatic_sc_bold))
    val caveat = FontFamily(Font(Res.font.caveat))
    val marck = FontFamily(Font(Res.font.marck_script))
    val gveret = FontFamily(Font(Res.font.gveret_levin))
    return remember(amatic, caveat, marck, gveret) {
        mapOf(
            HandwritingFonts.AmaticBold.resource to amatic,
            HandwritingFonts.Caveat.resource to caveat,
            HandwritingFonts.MarckScript.resource to marck,
            HandwritingFonts.GveretLevin.resource to gveret,
        )
    }
}

/** The typed name with each character in the style's font that covers its script. */
fun styledName(text: String, style: HandwritingStyle, families: Map<String, FontFamily>): AnnotatedString =
    buildAnnotatedString {
        for (c in text) {
            val font = style.fontFor(c) ?: style.fonts.first()
            withStyle(SpanStyle(fontFamily = families[font.resource])) { append(c) }
        }
    }

/** Draws signatures into bitmaps; rendering text needs a composable-scoped measurer and fonts. */
class SignatureRenderer(
    private val services: PlatformServices,
    private val families: Map<String, FontFamily>,
    private val measure: (AnnotatedString, TextStyle) -> androidx.compose.ui.text.TextLayoutResult,
    private val density: Density,
) {
    fun render(signature: Signature): ImageBitmap? = when (val c = signature.content) {
        is SignatureContent.Drawn -> renderDrawn(c, Color(signature.inkArgb))
        is SignatureContent.Photo -> services.decodeImage(c.png)
        is SignatureContent.Typed -> renderTyped(c, Color(signature.inkArgb))
    }

    fun renderTyped(typed: SignatureContent.Typed, ink: Color): ImageBitmap? {
        if (typed.text.isBlank()) return null
        val style = HandwritingFonts.style(typed.styleId)
        val layout = measure(styledName(typed.text, style, families), TextStyle(fontSize = 72.sp, color = ink))
        val pad = 16
        val w = layout.size.width + pad * 2
        val h = layout.size.height + pad * 2
        val bitmap = ImageBitmap(w, h)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), Size(w.toFloat(), h.toFloat())) {
            drawText(layout, topLeft = Offset(pad.toFloat(), pad.toFloat()))
        }
        return bitmap
    }
}

@Composable
fun rememberSignatureRenderer(services: PlatformServices): SignatureRenderer {
    val families = rememberHandwritingFamilies()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(families, measurer, density) {
        SignatureRenderer(services, families, { text, style -> measurer.measure(text, style) }, density)
    }
}

/** Renders strokes cropped to their bounds, about [targetHeightPx] tall, on a transparent background. */
fun renderDrawn(drawn: SignatureContent.Drawn, ink: Color, targetHeightPx: Int = 360): ImageBitmap? {
    val b = drawn.bounds() ?: return null
    val strokeWidthPad = max(drawn.width, drawn.height) * 0.012f
    val bw = max(b[2] - b[0], 1f) + strokeWidthPad * 2
    val bh = max(b[3] - b[1], 1f) + strokeWidthPad * 2
    val scale = (targetHeightPx / bh).coerceIn(0.5f, 6f)
    val w = (bw * scale).roundToInt().coerceAtLeast(1)
    val h = (bh * scale).roundToInt().coerceAtLeast(1)
    val bitmap = ImageBitmap(w, h)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply {
        color = ink
        style = PaintingStyle.Stroke
        strokeWidth = strokeWidthPad * scale
        strokeCap = StrokeCap.Round
        strokeJoin = StrokeJoin.Round
        isAntiAlias = true
    }
    fun map(p: InkPoint) = Offset((p.x - b[0] + strokeWidthPad) * scale, (p.y - b[1] + strokeWidthPad) * scale)
    for (stroke in drawn.strokes) {
        val pts = StrokeSmoothing.catmullRom(stroke.points)
        if (pts.isEmpty()) continue
        if (pts.size == 1) {
            canvas.drawCircle(map(pts[0]), paint.strokeWidth / 2, Paint().apply { color = ink; isAntiAlias = true })
            continue
        }
        val path = Path()
        val first = map(pts[0])
        path.moveTo(first.x, first.y)
        for (p in pts.drop(1)) map(p).let { path.lineTo(it.x, it.y) }
        canvas.drawPath(path, paint)
    }
    return bitmap
}
