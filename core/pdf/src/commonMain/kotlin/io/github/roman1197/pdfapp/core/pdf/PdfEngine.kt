package io.github.roman1197.pdfapp.core.pdf

import io.github.roman1197.pdfapp.core.model.DocumentPages
import io.github.roman1197.pdfapp.core.model.EditOp
import io.github.roman1197.pdfapp.core.model.FormField
import io.github.roman1197.pdfapp.core.model.PageId
import io.github.roman1197.pdfapp.core.model.SizePt

/** A file the engine reads: always the app's private working copy (cache/work/<uuid>.pdf). */
data class DocSource(val path: String)

/** A file the engine writes: always a private temp file; [SafeSave] moves it to where the person chose. */
data class DocTarget(val path: String)

/** Raw pixels, ARGB_8888, row-major. Shared code turns this into an ImageBitmap. */
class RenderedPage(val widthPx: Int, val heightPx: Int, val argb: IntArray)

enum class PageSizeOption { A4, Letter, FitImage }

data class PageOptions(val size: PageSizeOption = PageSizeOption.A4, val jpegQuality: Int = 80)

class PasswordRequiredException(val wrongPassword: Boolean) : Exception("Password required")

interface PdfEngine {
    suspend fun open(source: DocSource, password: String? = null): PdfDoc

    suspend fun imagesToPdf(images: List<DocSource>, options: PageOptions, target: DocTarget)
}

interface PdfDoc : AutoCloseable {
    /**
     * Pages as opened, each with its stable [PageId] and boxes (MediaBox, CropBox, /Rotate).
     * IDs are assigned once, here; ops refer to them for the rest of the session.
     */
    val pages: DocumentPages

    /** Renders the page as the person sees it: CropBox, /Rotate applied, [widthPx] wide. */
    suspend fun render(page: PageId, widthPx: Int): RenderedPage

    /** Form fields with their widgets keyed by [PageId]. */
    suspend fun formFields(): List<FormField>

    /**
     * Applies [ops] to a copy and writes it to [target]. Never touches the source.
     * Pages come out in the order of [DocumentPages] after the ops; draw ops on deleted pages are dropped.
     */
    suspend fun save(ops: List<EditOp>, target: DocTarget, flattenForms: Boolean)
}

/** Default page sizes in points. */
object PaperSizes {
    val A4 = SizePt(595.276f, 841.89f)
    val Letter = SizePt(612f, 792f)
}
