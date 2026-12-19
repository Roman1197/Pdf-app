package io.github.roman1197.pdfapp.spike

import io.github.roman1197.pdfapp.core.model.EditOp
import io.github.roman1197.pdfapp.core.model.FieldType
import io.github.roman1197.pdfapp.core.model.FieldValue
import io.github.roman1197.pdfapp.core.model.PageId
import io.github.roman1197.pdfapp.core.model.PageTransform
import io.github.roman1197.pdfapp.core.model.PngImage
import io.github.roman1197.pdfapp.core.model.PointPt
import io.github.roman1197.pdfapp.core.model.RectPx
import io.github.roman1197.pdfapp.core.model.SizePt
import io.github.roman1197.pdfapp.core.model.StampPlacement
import io.github.roman1197.pdfapp.core.model.TextStyle
import io.github.roman1197.pdfapp.core.pdf.DocSource
import io.github.roman1197.pdfapp.core.pdf.DocTarget
import io.github.roman1197.pdfapp.core.pdf.PageOptions
import io.github.roman1197.pdfapp.core.pdf.PasswordRequiredException
import kotlinx.coroutines.test.runTest
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.encryption.AccessPermission
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import java.awt.image.BufferedImage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PdfBoxEngineTest {
    private val engine = PdfBoxEngine()

    private fun pageText(file: File): List<String> = PDDocument.load(file).use { doc ->
        (1..doc.numberOfPages).map { n ->
            PDFTextStripper().apply { startPage = n; endPage = n }.getText(doc).trim()
        }
    }

    @Test
    fun hebrewAndRussianFormFieldsFillAndFlatten() = runTest {
        val src = Fixtures.file("form.pdf").also(Fixtures::form)
        val hebrew = "ישראל ישראלי"
        val russian = "Иван Петров"
        val mixed = "ת.ז. 123456789"
        engine.open(DocSource(src.path)).use { doc ->
            val fields = doc.formFields().associateBy { it.name }
            assertEquals(FieldType.Text, fields.getValue("name_he").type)
            assertEquals(FieldType.CheckBox, fields.getValue("agree").type)
            assertEquals(doc.pages.ids.first(), fields.getValue("name_ru").widgets.single().page)

            val ops = listOf(
                EditOp.SetField("name_he", FieldValue.Text(hebrew)),
                EditOp.SetField("name_ru", FieldValue.Text(russian)),
                EditOp.SetField("note_he", FieldValue.Text(mixed)),
                EditOp.SetField("agree", FieldValue.Checked(true)),
            )
            doc.save(ops, DocTarget(Fixtures.file("form-filled.pdf").path), flattenForms = false)
            doc.save(ops, DocTarget(Fixtures.file("form-flattened.pdf").path), flattenForms = true)
        }

        // Editable copy: /V keeps logical order; the visual appearance is what PDFBox drew.
        PDDocument.load(Fixtures.file("form-filled.pdf")).use { out ->
            val form = out.documentCatalog.acroForm
            assertEquals(hebrew, (form.getField("name_he") as PDTextField).cosObject.getString(COSName.V))
            assertEquals(russian, form.getField("name_ru").valueAsString)
            assertEquals("Yes", form.getField("agree").valueAsString.let { if (it == "Off") "Off" else "Yes" })
            assertTrue(form.getField("name_he").widgets.single().appearance?.normalAppearance != null)
        }
        // Reopening the filled copy with the engine reads the values back.
        engine.open(DocSource(Fixtures.file("form-filled.pdf").path)).use { doc ->
            val values = doc.formFields().associate { it.name to it.value }
            assertEquals(FieldValue.Text(russian), values["name_ru"])
            assertEquals(FieldValue.Checked(true), values["agree"])
        }

        // Flattened copy: no fields left, text is part of the page in all three scripts.
        PDDocument.load(Fixtures.file("form-flattened.pdf")).use { out ->
            assertTrue(out.documentCatalog.acroForm?.fields.isNullOrEmpty())
        }
        val text = pageText(Fixtures.file("form-flattened.pdf")).single()
        assertTrue(text.contains(russian), "Russian text in page: $text")
        assertTrue(hebrew.filter { !it.isWhitespace() }.all { it in text }, "Hebrew letters in page: $text")
        assertTrue(text.contains("123456789"), "digits keep their order: $text")
    }

    @Test
    fun bidiReordersOnlyRightToLeftText() {
        assertEquals("Иван Петров", BidiText.toVisual("Иван Петров"))
        assertEquals("םולש", BidiText.toVisual("שלום"))
        // Numbers inside Hebrew keep their left-to-right order.
        assertTrue(BidiText.toVisual("ת.ז. 123").contains("123"))
    }

    @Test
    fun stampLandsWhereTheOverlayShowedItOnRotatedAndCroppedPages() = runTest {
        for (rotate in listOf(0, 90, 180, 270)) {
            val src = Fixtures.file("stamp-src-$rotate.pdf")
            Fixtures.labelledPages(src, listOf("ROTATE $rotate")) { _, page ->
                page.mediaBox = PDRectangle(-20f, 10f, 612f, 792f)   // offset MediaBox
                page.cropBox = PDRectangle(50f, 60f, 500f, 700f)     // offset, smaller CropBox
                page.rotation = rotate
            }
            val out = Fixtures.file("stamp-$rotate.pdf")
            val screenRect = RectPx(100f, 100f, 300f, 200f) // where the person dropped it, at 1 px per pt
            engine.open(DocSource(src.path)).use { doc ->
                val page = doc.pages.ids.single()
                val t = PageTransform(doc.pages[page].box, scale = 1f)
                val op = EditOp.PlaceImage(page, StampPlacement.fromScreen(t, screenRect), PngImage(Fixtures.twoColourPng()))
                doc.save(listOf(op), DocTarget(out.path), flattenForms = false)
            }
            val img: BufferedImage = PDDocument.load(out).use { PDFRenderer(it).renderImage(0, 1f) }
            fun rgb(x: Int, y: Int) = img.getRGB(x, y) and 0xFFFFFF
            assertEquals(0xFF0000, rgb(150, 150), "rotate $rotate: left half red")
            assertEquals(0x0000FF, rgb(250, 150), "rotate $rotate: right half blue")
            assertEquals(0xFFFFFF, rgb(90, 150), "rotate $rotate: nothing left of the stamp")
            assertEquals(0xFFFFFF, rgb(200, 215), "rotate $rotate: nothing below the stamp")
        }
    }

    @Test
    fun pageOpsFollowPageIdsNotNumbers() = runTest {
        val src = Fixtures.file("pages-src.pdf").also { Fixtures.labelledPages(it, listOf("AAA", "BBB", "CCC", "DDD")) }
        val out = Fixtures.file("pages.pdf")
        engine.open(DocSource(src.path)).use { doc ->
            val (a, b, c, d) = doc.pages.ids
            val blank = doc.pages.nextPageId()
            val ops = listOf(
                EditOp.AddText(d, PointPt(100f, 500f), "on D", TextStyle()),
                EditOp.DeletePage(b),                        // D is now "page 3"
                EditOp.MovePage(d, 0),                       // ...and now "page 1"
                EditOp.RotatePage(c, 90),
                EditOp.InsertBlankPage(blank, 2, SizePt(595f, 842f)),
                EditOp.AddText(blank, PointPt(100f, 700f), "Привет שלום", TextStyle(sizePt = 20f)),
            )
            doc.save(ops, DocTarget(out.path), flattenForms = false)
            assertEquals(listOf(a, b, c, d), doc.pages.ids, "the open document is not changed by save")
        }
        val texts = pageText(out)
        assertEquals(4, texts.size)
        assertTrue(texts[0].startsWith("DDD") && texts[0].contains("on D"), texts[0])
        assertEquals("AAA", texts[1])
        assertTrue(texts[2].contains("Привет"), texts[2])
        assertEquals("CCC", texts[3].filterNot { it.isWhitespace() }, "rotated page reads top to bottom")
        PDDocument.load(out).use {
            assertEquals(90, it.getPage(3).rotation)
            assertEquals(0, it.getPage(0).rotation)
        }
    }

    @Test
    fun passwordProtectedFilesAskForThePassword() = runTest {
        val file = Fixtures.file("locked.pdf")
        Fixtures.labelledPages(Fixtures.file("plain.pdf"), listOf("SECRET"))
        PDDocument.load(Fixtures.file("plain.pdf")).use {
            it.protect(StandardProtectionPolicy("owner", "1234", AccessPermission()).apply { encryptionKeyLength = 128 })
            it.save(file)
        }
        assertFailsWith<PasswordRequiredException> { engine.open(DocSource(file.path)) }
        val wrong = assertFailsWith<PasswordRequiredException> { engine.open(DocSource(file.path), "0000") }
        assertTrue(wrong.wrongPassword)
        engine.open(DocSource(file.path), "1234").use { assertEquals(1, it.pages.size) }
    }

    @Test
    fun photosToPdf() = runTest {
        val png = Fixtures.file("photo.png").apply { writeBytes(Fixtures.twoColourPng()) }
        val out = Fixtures.file("photos.pdf")
        engine.imagesToPdf(listOf(DocSource(png.path), DocSource(png.path)), PageOptions(), DocTarget(out.path))
        engine.open(DocSource(out.path)).use { doc ->
            assertEquals(2, doc.pages.size)
            assertEquals(595, doc.pages[PageId(0)].box.displaySize.width.toInt())
        }
    }
}
