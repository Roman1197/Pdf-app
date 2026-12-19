package io.github.roman1197.pdfapp.spike

import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceCharacteristicsDictionary
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm
import org.apache.pdfbox.pdmodel.interactive.form.PDCheckBox
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

object Fixtures {
    val outDir: File = File(System.getProperty("spike.out") ?: "build/spike-output").apply { mkdirs() }

    fun file(name: String) = File(outDir, name)

    /** Pages with a big label each, so tests can tell them apart after reordering. */
    fun labelledPages(file: File, labels: List<String>, configure: (Int, PDPage) -> Unit = { _, _ -> }) {
        PDDocument().use { doc ->
            labels.forEachIndexed { i, label ->
                val page = PDPage(PDRectangle.LETTER)
                configure(i, page)
                doc.addPage(page)
                PDPageContentStream(doc, page).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA_BOLD, 36f)
                    it.newLineAtOffset(100f, 600f)
                    it.showText(label)
                    it.endText()
                }
            }
            doc.save(file)
        }
    }

    /** A form like the ones the person fills: Hebrew name, Russian name, ID number, a checkbox. */
    fun form(file: File) {
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val form = PDAcroForm(doc)
            doc.documentCatalog.acroForm = form
            val dr = PDResources()
            dr.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
            form.defaultResources = dr
            form.defaultAppearance = "/Helv 0 Tf 0 g"

            fun text(name: String, y: Float, rtl: Boolean = false) {
                val f = PDTextField(form)
                f.partialName = name
                f.defaultAppearance = "/Helv 12 Tf 0 g"
                if (rtl) f.q = PDTextField.QUADDING_RIGHT
                val w = PDAnnotationWidget()
                w.rectangle = PDRectangle(50f, y, 400f, 24f)
                w.page = page
                w.appearanceCharacteristics = PDAppearanceCharacteristicsDictionary(org.apache.pdfbox.cos.COSDictionary()).apply {
                    borderColour = org.apache.pdfbox.pdmodel.graphics.color.PDColor(floatArrayOf(0f, 0f, 0f), org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE)
                }
                f.widgets = listOf(w)
                page.annotations.add(w)
                form.fields.add(f)
            }
            text("name_he", 700f, rtl = true)
            text("name_ru", 650f)
            text("note_he", 600f, rtl = true)

            val cb = PDCheckBox(form)
            cb.partialName = "agree"
            val w = PDAnnotationWidget()
            w.rectangle = PDRectangle(50f, 550f, 20f, 20f)
            w.page = page
            cb.widgets = listOf(w)
            page.annotations.add(w)
            form.fields.add(cb)
            doc.save(file)
        }
    }

    /** A 200x100 PNG: left half red, right half blue, so orientation is visible after rendering. */
    fun twoColourPng(): ByteArray {
        val img = BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = Color.RED; g.fillRect(0, 0, 100, 100)
        g.color = Color.BLUE; g.fillRect(100, 0, 100, 100)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }
}
