package io.github.roman1197.pdfapp.spike

import com.ibm.icu.text.Bidi
import io.github.roman1197.pdfapp.core.model.DocumentPages
import io.github.roman1197.pdfapp.core.model.EditOp
import io.github.roman1197.pdfapp.core.model.FieldType
import io.github.roman1197.pdfapp.core.model.FieldValue
import io.github.roman1197.pdfapp.core.model.FieldWidget
import io.github.roman1197.pdfapp.core.model.FormField
import io.github.roman1197.pdfapp.core.model.PageBox
import io.github.roman1197.pdfapp.core.model.PageId
import io.github.roman1197.pdfapp.core.model.PageSource
import io.github.roman1197.pdfapp.core.model.PageTransform
import io.github.roman1197.pdfapp.core.model.RectPt
import io.github.roman1197.pdfapp.core.model.apply
import io.github.roman1197.pdfapp.core.pdf.DocSource
import io.github.roman1197.pdfapp.core.pdf.DocTarget
import io.github.roman1197.pdfapp.core.pdf.PageOptions
import io.github.roman1197.pdfapp.core.pdf.PageSizeOption
import io.github.roman1197.pdfapp.core.pdf.PaperSizes
import io.github.roman1197.pdfapp.core.pdf.PasswordRequiredException
import io.github.roman1197.pdfapp.core.pdf.PdfDoc
import io.github.roman1197.pdfapp.core.pdf.PdfEngine
import io.github.roman1197.pdfapp.core.pdf.RenderedPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.interactive.form.PDCheckBox
import org.apache.pdfbox.pdmodel.interactive.form.PDChoice
import org.apache.pdfbox.pdmodel.interactive.form.PDField
import org.apache.pdfbox.pdmodel.interactive.form.PDRadioButton
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField
import org.apache.pdfbox.pdmodel.interactive.form.PDTerminalField
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.util.Matrix
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.sin

class PdfBoxEngine : PdfEngine {
    override suspend fun open(source: DocSource, password: String?): PdfDoc = withContext(Dispatchers.IO) {
        val doc = try {
            PDDocument.load(File(source.path), password ?: "")
        } catch (e: InvalidPasswordException) {
            throw PasswordRequiredException(wrongPassword = password != null)
        }
        PdfBoxDoc(source, password, doc)
    }

    override suspend fun imagesToPdf(images: List<DocSource>, options: PageOptions, target: DocTarget) =
        withContext(Dispatchers.IO) {
            PDDocument().use { doc ->
                for (src in images) {
                    val img = PDImageXObject.createFromFile(src.path, doc)
                    val size = when (options.size) {
                        PageSizeOption.A4 -> PDRectangle(PaperSizes.A4.width, PaperSizes.A4.height)
                        PageSizeOption.Letter -> PDRectangle(PaperSizes.Letter.width, PaperSizes.Letter.height)
                        PageSizeOption.FitImage -> PDRectangle(img.width.toFloat(), img.height.toFloat())
                    }
                    val page = PDPage(size)
                    doc.addPage(page)
                    val scale = minOf(size.width / img.width, size.height / img.height)
                    val w = img.width * scale
                    val h = img.height * scale
                    PDPageContentStream(doc, page).use {
                        it.drawImage(img, (size.width - w) / 2, (size.height - h) / 2, w, h)
                    }
                }
                doc.save(target.path)
            }
        }
}

class PdfBoxDoc internal constructor(
    private val source: DocSource,
    private val password: String?,
    private val doc: PDDocument,
) : PdfDoc {

    override val pages: DocumentPages = DocumentPages.open(doc.pages.map { it.pageBox() })

    private fun originalIndex(id: PageId): Int =
        (pages[id].source as? PageSource.Original)?.index ?: error("$id is not an original page")

    override suspend fun render(page: PageId, widthPx: Int): RenderedPage = withContext(Dispatchers.IO) {
        val box = pages[page].box
        val scale = widthPx / box.displaySize.width
        val img = PDFRenderer(doc).renderImage(originalIndex(page), scale)
        val argb = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        RenderedPage(img.width, img.height, argb)
    }

    override suspend fun formFields(): List<FormField> = withContext(Dispatchers.IO) {
        val form = doc.documentCatalog.acroForm ?: return@withContext emptyList()
        val pageIdOf = HashMap<Any, PageId>()
        doc.pages.forEachIndexed { i, p -> pageIdOf[p.cosObject] = pages.pages[i].id }
        form.fieldTree.filterIsInstance<PDTerminalField>().map { field ->
            val widgets = field.widgets.mapNotNull { w ->
                val pageCos = w.page?.cosObject ?: doc.pages.firstOrNull { p -> p.annotations.any { it.cosObject == w.cosObject } }?.cosObject
                val id = pageCos?.let(pageIdOf::get) ?: return@mapNotNull null
                val r = w.rectangle
                val on = w.appearance?.normalAppearance?.takeIf { it.isSubDictionary }?.subDictionary?.keys?.map { it.name }?.firstOrNull { it != "Off" }
                FieldWidget(id, RectPt(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY), on)
            }
            FormField(
                name = field.fullyQualifiedName,
                type = field.fieldType(),
                widgets = widgets,
                value = field.currentValue(),
                options = (field as? PDChoice)?.optionsDisplayValues.orEmpty(),
                readOnly = field.isReadOnly,
                required = field.isRequired,
            )
        }
    }

    override suspend fun save(ops: List<EditOp>, target: DocTarget, flattenForms: Boolean) = withContext(Dispatchers.IO) {
        // Work on a fresh load of the source so this document stays as opened.
        PDDocument.load(File(source.path), password ?: "").use { out ->
            out.isAllSecurityToBeRemoved = false
            val originals = out.pages.toList()
            // Make inherited attributes explicit before pages move around the page tree.
            for (p in originals) {
                p.mediaBox = p.mediaBox
                if (p.cosObject.containsKey(COSName.CROP_BOX) || p.cropBox != p.mediaBox) p.cropBox = p.cropBox
                p.resources = p.resources ?: PDResources()
                p.rotation = p.rotation
            }

            // Page objects by ID, creating blank pages as ops introduce them.
            val byId = HashMap<PageId, PDPage>()
            pages.pages.forEach { byId[it.id] = originals[(it.source as PageSource.Original).index] }
            var state = pages
            val fonts = FontSet(out)

            for (op in ops) {
                if (op is EditOp.InsertBlankPage) {
                    byId[op.page] = PDPage(PDRectangle(op.size.width, op.size.height))
                }
                // Draw ops use the page's boxes as they are at that moment in the sequence.
                when (op) {
                    is EditOp.PlaceImage -> stamp(out, byId.getValue(op.page), state[op.page].box, op)
                    is EditOp.AddText -> drawText(out, byId.getValue(op.page), state[op.page].box, op, fonts)
                    is EditOp.SetField -> setField(out, op, fonts)
                    else -> Unit
                }
                state = state.apply(op)
            }

            val acroForm = out.documentCatalog.acroForm
            val finalPages = state.pages.map { byId.getValue(it.id).also { p -> p.rotation = it.box.rotate } }
            val removed = originals.filter { p -> finalPages.none { it === p } }.toSet()

            if (acroForm != null) {
                // Drop fields whose every widget sat on a deleted page.
                val gone = acroForm.fieldTree.filter { f ->
                    f is PDTerminalField && f.widgets.isNotEmpty() && f.widgets.all { w -> removed.any { it.cosObject == w.page?.cosObject } }
                }.map { it.fullyQualifiedName }.toSet()
                if (gone.isNotEmpty()) acroForm.fields = acroForm.fields.filterNot { it.fullyQualifiedName in gone }
                if (flattenForms) acroForm.flatten(acroForm.fieldTree.filterIsInstance<PDTerminalField>().toList(), false)
            }

            // Rebuild the page tree in the final order.
            val tree = out.pages
            while (tree.count > 0) tree.remove(0)
            finalPages.forEach(tree::add)
            out.save(target.path)
        }
    }

    override fun close() = doc.close()

    private fun stamp(out: PDDocument, page: PDPage, box: PageBox, op: EditOp.PlaceImage) {
        val bitmap = ImageIO.read(op.image.bytes.inputStream()) ?: error("Not a PNG/JPEG image")
        val img = LosslessFactory.createFromImage(out, bitmap) // keeps the alpha channel
        val m = op.placement.imageMatrix(box)
        PDPageContentStream(out, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
            it.transform(Matrix(m.a, m.b, m.c, m.d, m.e, m.f))
            it.drawImage(img, 0f, 0f, 1f, 1f)
        }
    }

    private fun drawText(out: PDDocument, page: PDPage, box: PageBox, op: EditOp.AddText, fonts: FontSet) {
        val font = fonts.forText(op.text)
        val visual = BidiText.toVisual(op.text)
        val theta = Math.toRadians(PageTransform(box, 1f).userSpaceRotationCcw().toDouble())
        val c = op.style.colorArgb
        PDPageContentStream(out, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
            it.beginText()
            it.setFont(font, op.style.sizePt)
            it.setNonStrokingColor(((c shr 16) and 0xFF).toInt(), ((c shr 8) and 0xFF).toInt(), (c and 0xFF).toInt())
            it.setTextMatrix(Matrix(cos(theta).toFloat(), sin(theta).toFloat(), -sin(theta).toFloat(), cos(theta).toFloat(), op.at.x, op.at.y))
            it.showText(visual)
            it.endText()
        }
    }

    private fun setField(out: PDDocument, op: EditOp.SetField, fonts: FontSet) {
        val form = out.documentCatalog.acroForm ?: error("No form in this document")
        val field = form.getField(op.name) ?: error("No field ${op.name}")
        when (val v = op.value) {
            is FieldValue.Text -> {
                val tf = field as PDTextField
                // The standard fonts have no Hebrew or Cyrillic: embed a font that covers the value.
                val font = fonts.forText(v.value)
                val name = form.defaultResources.add(font)
                tf.defaultAppearance = "/${name.name} 0 Tf 0 g"
                // PDFBox does not reorder right-to-left text, so the appearance gets visual order,
                // while /V keeps the logical text that other viewers and later edits expect.
                tf.setValue(BidiText.toVisual(v.value))
                tf.cosObject.setString(COSName.V, v.value)
            }
            is FieldValue.Checked -> (field as PDCheckBox).let { if (v.checked) it.check() else it.unCheck() }
            is FieldValue.Radio -> (field as PDRadioButton).setValue(v.option ?: "Off")
            is FieldValue.Choice -> (field as PDChoice).setValue(v.selected)
        }
    }
}

/**
 * The font embedded for form values and free text.
 *
 * A form field's appearance uses exactly one font (its /DA), so that font must cover every script a
 * value can mix: "ת.ז. 123456789", "Иван", Latin. Noto Sans Hebrew has no digits or Latin and Noto Sans
 * has no Hebrew, so a Noto pair fails on real Israeli forms (the spike's first finding). Open Sans
 * (OFL, static Regular from googlefonts/opensans) covers Hebrew, Cyrillic, Greek and Latin in one file.
 */
private class FontSet(private val doc: PDDocument) {
    private val font: PDType0Font by lazy {
        val stream = javaClass.getResourceAsStream("/fonts/OpenSans-Regular.ttf") ?: error("Missing font")
        // Not subset: form fields regenerate appearances later and need every glyph.
        stream.use { PDType0Font.load(doc, it, false) }
    }

    @Suppress("UNUSED_PARAMETER")
    fun forText(text: String): PDType0Font = font
}

object BidiText {
    /** Logical → visual order for drawing with engines that do not run the bidi algorithm. */
    fun toVisual(text: String): String {
        if (text.none { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }) {
            return text
        }
        val bidi = Bidi()
        bidi.setPara(text, Bidi.LEVEL_DEFAULT_LTR, null)
        return bidi.writeReordered(Bidi.DO_MIRRORING.toInt())
    }
}

private fun PDPage.pageBox(): PageBox {
    val m = mediaBox
    val c = cropBox
    return PageBox(
        mediaBox = RectPt(m.lowerLeftX, m.lowerLeftY, m.upperRightX, m.upperRightY),
        cropBox = RectPt(c.lowerLeftX, c.lowerLeftY, c.upperRightX, c.upperRightY),
        rotate = rotation,
    )
}

private fun PDField.fieldType(): FieldType = when (this) {
    is PDTextField -> FieldType.Text
    is PDCheckBox -> FieldType.CheckBox
    is PDRadioButton -> FieldType.RadioGroup
    is PDChoice -> FieldType.Choice
    is PDSignatureField -> FieldType.Signature
    else -> FieldType.Text
}

private fun PDField.currentValue(): FieldValue? = when (this) {
    is PDTextField -> FieldValue.Text(value ?: "")
    is PDCheckBox -> FieldValue.Checked(isChecked)
    is PDRadioButton -> FieldValue.Radio(value.takeIf { it != "Off" })
    is PDChoice -> FieldValue.Choice(value)
    else -> null
}
