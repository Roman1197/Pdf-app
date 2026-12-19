package io.github.roman1197.pdfapp.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import io.github.roman1197.pdfapp.core.pdf.PageOptions
import io.github.roman1197.pdfapp.core.pdf.PageSizeOption
import io.github.roman1197.pdfapp.core.pdf.PaperSizes
import io.github.roman1197.pdfapp.platform.PhotoPage
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min

object AndroidPhotos {
    /** Decodes [uri] upright (EXIF applied), with its long edge at most [maxPx]. */
    fun decode(context: Context, uri: Uri, maxPx: Int, extraQuarterTurns: Int = 0): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream returns null when only bounds are requested, so check the size instead.
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        val raw = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val exifDegrees = runCatching {
            resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
        val scale = min(1f, maxPx.toFloat() / max(raw.width, raw.height))
        val degrees = (exifDegrees + extraQuarterTurns * 90) % 360
        if (scale >= 1f && degrees == 0) return raw
        val m = Matrix().apply {
            postScale(scale, scale)
            postRotate(degrees.toFloat())
        }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it !== raw) raw.recycle() }
    }

    fun toPdf(context: Context, photos: List<PhotoPage>, options: PageOptions, out: File) {
        PDDocument().use { doc ->
            for (p in photos) {
                val bmp = decode(context, Uri.parse(p.photo.uri), 2000, p.quarterTurns) ?: continue
                val jpeg = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, options.jpegQuality, it) }.toByteArray()
                val landscape = bmp.width > bmp.height
                val (pw, ph) = when (options.size) {
                    PageSizeOption.A4 -> PaperSizes.A4.width to PaperSizes.A4.height
                    PageSizeOption.Letter -> PaperSizes.Letter.width to PaperSizes.Letter.height
                    // 150 dpi keeps a 2000 px photo at a sensible page size.
                    PageSizeOption.FitImage -> bmp.width * 72f / 150f to bmp.height * 72f / 150f
                }.let { (w, h) -> if (options.size != PageSizeOption.FitImage && landscape) h to w else w to h }
                val iw = bmp.width
                val ih = bmp.height
                bmp.recycle()
                val image = JPEGFactory.createFromByteArray(doc, jpeg)
                val page = PDPage(PDRectangle(pw, ph))
                doc.addPage(page)
                val margin = if (options.size == PageSizeOption.FitImage) 0f else 18f
                val s = min((pw - 2 * margin) / iw, (ph - 2 * margin) / ih)
                val w = iw * s
                val h = ih * s
                PDPageContentStream(doc, page).use { it.drawImage(image, (pw - w) / 2, (ph - h) / 2, w, h) }
            }
            require(doc.numberOfPages > 0) { "None of the photos could be read" }
            out.parentFile?.mkdirs()
            doc.save(out)
        }
    }

}
