package io.github.roman1197.pdfapp.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.icu.text.Bidi
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.util.Matrix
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
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/**
 * Writes edits with PdfBox-Android. Same logic as spike/pdfbox (tested on the JVM with Apache PDFBox,
 * which has the same API); keep the two in step.
 */
object PdfBoxWriter {
    private fun memory() = MemoryUsageSetting.setupMixed(32L * 1024 * 1024)

    fun load(file: File, password: String?): PDDocument = PDDocument.load(file, password ?: "", memory())

    fun pageBox(p: PDPage): PageBox {
        val m = p.mediaBox
        val c = p.cropBox
        return PageBox(
            mediaBox = RectPt(m.lowerLeftX, m.lowerLeftY, m.upperRightX, m.upperRightY),
            cropBox = RectPt(c.lowerLeftX, c.lowerLeftY, c.upperRightX, c.upperRightY),
            rotate = p.rotation,
        )
    }

    fun formFields(doc: PDDocument, pages: DocumentPages): List<FormField> {
        val form = doc.documentCatalog.acroForm ?: return emptyList()
        val pageIdOf = HashMap<Any, PageId>()
        doc.pages.forEachIndexed { i, p -> pageIdOf[p.cosObject] = pages.pages[i].id }
        return form.fieldTree.filterIsInstance<PDTerminalField>().map { field ->
            val widgets = field.widgets.mapNotNull { w ->
                val pageCos = w.page?.cosObject
                    ?: doc.pages.firstOrNull { p -> p.annotations.any { it.cosObject == w.cosObject } }?.cosObject
                val id = pageCos?.let(pageIdOf::get) ?: return@mapNotNull null
                val r = w.rectangle ?: return@mapNotNull null
                val on = w.appearance?.normalAppearance?.takeIf { it.isSubDictionary }?.subDictionary?.keys?.map { it.name }?.firstOrNull { it != "Off" }
                FieldWidget(id, RectPt(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY), on)
            }
            FormField(
                name = field.fullyQualifiedName,
                type = fieldType(field),
                widgets = widgets,
                value = currentValue(field),
                options = (field as? PDChoice)?.optionsDisplayValues.orEmpty(),
                readOnly = field.isReadOnly,
                required = field.isRequired,
            )
        }
    }

    fun save(
        context: Context,
        source: File,
        password: String?,
        opened: DocumentPages,
        ops: List<EditOp>,
        target: File,
        flattenForms: Boolean,
        compressImages: Boolean = false,
    ) {
        load(source, password).use { out ->
            out.isAllSecurityToBeRemoved = true
            val originals = out.pages.toList()
            for (p in originals) {
                p.mediaBox = p.mediaBox
                p.cropBox = p.cropBox
                p.resources = p.resources ?: PDResources()
                p.rotation = p.rotation
            }
            val byId = HashMap<PageId, PDPage>()
            opened.pages.forEach { byId[it.id] = originals[(it.source as PageSource.Original).index] }
            var state = opened
            val font by lazy { context.assets.open("fonts/OpenSans-Regular.ttf").use { PDType0Font.load(out, it, false) } }

            for (op in ops) {
                if (op is EditOp.InsertBlankPage) byId[op.page] = PDPage(PDRectangle(op.size.width, op.size.height))
                when (op) {
                    is EditOp.PlaceImage -> stamp(out, byId.getValue(op.page), state[op.page].box, op)
                    is EditOp.AddText -> drawText(out, byId.getValue(op.page), state[op.page].box, op, font)
                    is EditOp.SetField -> setField(out, op, font)
                    else -> Unit
                }
                state = state.apply(op)
            }

            val acroForm = out.documentCatalog.acroForm
            val finalPages = state.pages.map { byId.getValue(it.id).also { p -> p.rotation = it.box.rotate } }
            val removed = originals.filter { p -> finalPages.none { it === p } }
            if (acroForm != null) {
                val gone = acroForm.fieldTree.filter { f ->
                    f is PDTerminalField && f.widgets.isNotEmpty() &&
                        f.widgets.all { w -> removed.any { it.cosObject == w.page?.cosObject } }
                }.map { it.fullyQualifiedName }.toSet()
                if (gone.isNotEmpty()) acroForm.fields = acroForm.fields.filterNot { it.fullyQualifiedName in gone }
                if (flattenForms) acroForm.flatten(acroForm.fieldTree.filterIsInstance<PDTerminalField>(), false)
            }
            val tree = out.pages
            while (tree.count > 0) tree.remove(0)
            finalPages.forEach(tree::add)
            if (compressImages) finalPages.forEach { shrinkImages(out, it.resources ?: return@forEach) }
            out.save(target)
        }
    }

    /** Re-encodes large opaque photos as smaller JPEGs (max 1600 px, quality 60) for "Save a smaller copy". */
    private fun shrinkImages(out: PDDocument, resources: PDResources, depth: Int = 0) {
        if (depth > 3) return
        for (name in resources.xObjectNames.toList()) {
            val x = runCatching { resources.getXObject(name) }.getOrNull() ?: continue
            if (x is PDFormXObject) { x.resources?.let { shrinkImages(out, it, depth + 1) }; continue }
            val img = x as? PDImageXObject ?: continue
            if (img.cosObject.containsKey(COSName.SMASK) || img.isStencil) continue
            val big = maxOf(img.width, img.height)
            if (big < 400) continue
            val bitmap = runCatching { img.image }.getOrNull() ?: continue
            val scale = minOf(1f, 1600f / big)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            } else bitmap
            val jpeg = JPEGFactory.createFromImage(out, scaled, 0.6f)
            val before = img.cosObject.length
            if (jpeg.cosObject.length < before) resources.put(name, jpeg)
        }
    }

    private fun stamp(out: PDDocument, page: PDPage, box: PageBox, op: EditOp.PlaceImage) {
        val bytes = op.image.bytes
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Not an image")
        val img = LosslessFactory.createFromImage(out, bitmap)
        val m = op.placement.imageMatrix(box)
        PDPageContentStream(out, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
            it.transform(Matrix(m.a, m.b, m.c, m.d, m.e, m.f))
            it.drawImage(img, 0f, 0f, 1f, 1f)
        }
    }

    private fun drawText(out: PDDocument, page: PDPage, box: PageBox, op: EditOp.AddText, font: PDType0Font) {
        val theta = Math.toRadians(PageTransform(box, 1f).userSpaceRotationCcw().toDouble())
        val c = op.style.colorArgb
        PDPageContentStream(out, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
            it.beginText()
            it.setFont(font, op.style.sizePt)
            it.setNonStrokingColor(((c shr 16) and 0xFF).toInt(), ((c shr 8) and 0xFF).toInt(), (c and 0xFF).toInt())
            it.setTextMatrix(Matrix(cos(theta).toFloat(), sin(theta).toFloat(), -sin(theta).toFloat(), cos(theta).toFloat(), op.at.x, op.at.y))
            it.showText(toVisual(op.text))
            it.endText()
        }
    }

    private fun setField(out: PDDocument, op: EditOp.SetField, font: PDType0Font) {
        val form = out.documentCatalog.acroForm ?: return
        val field = form.getField(op.name) ?: return
        when (val v = op.value) {
            is FieldValue.Text -> {
                val tf = field as? PDTextField ?: return
                val resources = form.defaultResources ?: PDResources().also { form.defaultResources = it }
                val name = resources.add(font)
                tf.defaultAppearance = "/${name.name} 0 Tf 0 g"
                tf.setValue(toVisual(v.value))
                tf.cosObject.setString(COSName.V, v.value)
            }
            is FieldValue.Checked -> (field as? PDCheckBox)?.let { if (v.checked) it.check() else it.unCheck() }
            is FieldValue.Radio -> (field as? PDRadioButton)?.setValue(v.option ?: "Off")
            is FieldValue.Choice -> (field as? PDChoice)?.setValue(v.selected)
        }
    }

    /** Logical → visual order; PDFBox does not run the bidi algorithm itself. */
    fun toVisual(text: String): String {
        if (text.none { Character.getDirectionality(it) == Character.DIRECTIONALITY_RIGHT_TO_LEFT }) return text
        val bidi = Bidi()
        bidi.setPara(text, Bidi.LEVEL_DEFAULT_LTR, null)
        return bidi.writeReordered(Bidi.DO_MIRRORING.toInt())
    }

    private fun fieldType(f: PDField): FieldType = when (f) {
        is PDTextField -> FieldType.Text
        is PDCheckBox -> FieldType.CheckBox
        is PDRadioButton -> FieldType.RadioGroup
        is PDChoice -> FieldType.Choice
        is PDSignatureField -> FieldType.Signature
        else -> FieldType.Text
    }

    private fun currentValue(f: PDField): FieldValue? = when (f) {
        is PDTextField -> FieldValue.Text(f.value ?: "")
        is PDCheckBox -> FieldValue.Checked(f.isChecked)
        is PDRadioButton -> FieldValue.Radio(f.value.takeIf { it != "Off" })
        is PDChoice -> FieldValue.Choice(f.value)
        else -> null
    }
}
