package io.github.roman1197.pdfapp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/** The app mark: a page with a folded corner and a signature. Same shapes as docs/logo/pdf-app-logo.svg (512 grid). */
@Composable
fun AppLogo(size: Dp) {
    Canvas(Modifier.size(size)) {
        val k = this.size.minDimension / 512f
        val blue = Color(0xFF2F6FEB)

        drawRoundRect(color = blue, cornerRadius = CornerRadius(112 * k))

        val page = Path().apply {
            moveTo(176 * k, 128 * k)
            lineTo(288 * k, 128 * k)
            lineTo(368 * k, 208 * k)
            lineTo(368 * k, 464 * k)
            lineTo(344 * k, 488 * k)
            lineTo(176 * k, 488 * k)
            lineTo(152 * k, 464 * k)
            lineTo(152 * k, 152 * k)
            close()
        }
        drawPath(page, Color.White)

        val fold = Path().apply {
            moveTo(288 * k, 128 * k)
            lineTo(368 * k, 208 * k)
            lineTo(320 * k, 208 * k)
            lineTo(288 * k, 176 * k)
            close()
        }
        drawPath(fold, Color(0xFFBFD6FB))

        val rules = Path().apply {
            moveTo(208 * k, 224 * k); lineTo(304 * k, 224 * k)
            moveTo(208 * k, 256 * k); lineTo(328 * k, 256 * k)
        }
        drawPath(rules, Color(0xFFD1DCEF), style = Stroke(width = 16 * k, cap = StrokeCap.Round))

        val signature = Path().apply {
            moveTo(208 * k, 352 * k)
            cubicTo(232 * k, 288 * k, 256 * k, 288 * k, 264 * k, 328 * k)
            cubicTo(272 * k, 368 * k, 288 * k, 360 * k, 296 * k, 336 * k)
            cubicTo(304 * k, 312 * k, 320 * k, 288 * k, 336 * k, 312 * k)
            cubicTo(352 * k, 336 * k, 360 * k, 336 * k, 368 * k, 320 * k)
            cubicTo(376 * k, 304 * k, 392 * k, 288 * k, 408 * k, 312 * k)
        }
        drawPath(
            signature,
            blue,
            style = Stroke(width = 22 * k, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
