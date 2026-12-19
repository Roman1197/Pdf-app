package io.github.roman1197.pdfapp.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EditSessionTest {
    private val letter = PageBox(RectPt(0f, 0f, 612f, 792f))
    private fun session(n: Int) = EditSession(DocumentPages.open(List(n) { letter }))
    private val stamp = PngImage(byteArrayOf(1, 2, 3))
    private fun place(page: PageId) =
        EditOp.PlaceImage(page, StampPlacement(PointPt(100f, 100f), SizePt(50f, 20f)), stamp)

    @Test
    fun pagesGetStableIdsInFileOrder() {
        val s = session(3)
        assertEquals(listOf(PageId(0), PageId(1), PageId(2)), s.pages.ids)
        assertEquals(PageSource.Original(2), s.pages[PageId(2)].source)
    }

    @Test
    fun signatureStaysOnItsPageWhenEarlierPagesMoveOrGo() {
        val s = session(5)
        val target = PageId(4) // "page 5"
        s.perform(place(target))
        s.perform(EditOp.DeletePage(PageId(1)))
        s.perform(EditOp.MovePage(PageId(4), 0))
        assertEquals(listOf(PageId(4), PageId(0), PageId(2), PageId(3)), s.pages.ids)
        assertEquals(1, s.opsOn(target).size)
        assertEquals(PageSource.Original(4), s.pages.pages.first().source)
    }

    @Test
    fun undoRedoReplaysPageStructure() {
        val s = session(3)
        s.perform(EditOp.RotatePage(PageId(0), 90))
        s.perform(EditOp.DeletePage(PageId(2)))
        assertEquals(2, s.pages.size)
        assertEquals(Rotation.R90, s.pages[PageId(0)].box.rotation)
        s.undo()
        assertEquals(3, s.pages.size)
        s.undo()
        assertEquals(Rotation.R0, s.pages[PageId(0)].box.rotation)
        assertFalse(s.canUndo)
        s.redo(); s.redo()
        assertEquals(listOf(PageId(0), PageId(1)), s.pages.ids)
        assertFalse(s.canRedo)
    }

    @Test
    fun newActionClearsRedo() {
        val s = session(2)
        s.perform(EditOp.RotatePage(PageId(0), 90))
        s.undo()
        s.perform(EditOp.RotatePage(PageId(1), 180))
        assertFalse(s.canRedo)
    }

    @Test
    fun insertedPagesGetFreshIdsThatSurviveRedo() {
        val s = session(2)
        val id = s.newPageId()
        assertEquals(PageId(2), id)
        s.perform(EditOp.InsertBlankPage(id, 1, SizePt(595f, 842f)))
        s.perform(place(id))
        assertEquals(listOf(PageId(0), id, PageId(1)), s.pages.ids)
        s.undo(); s.undo()
        s.redo(); s.redo()
        assertEquals(listOf(PageId(0), id, PageId(1)), s.pages.ids)
        assertEquals(1, s.opsOn(id).size)
    }

    @Test
    fun opsOnMissingPagesAreRejected() {
        val s = session(2)
        s.perform(EditOp.DeletePage(PageId(1)))
        assertFailsWith<IllegalArgumentException> { s.perform(place(PageId(1))) }
        assertFailsWith<IllegalArgumentException> { s.perform(EditOp.DeletePage(PageId(0))) }
        assertFailsWith<IllegalArgumentException> {
            s.perform(EditOp.InsertBlankPage(PageId(0), 0, SizePt(1f, 1f)))
        }
    }

    @Test
    fun lastFieldValueWins() {
        val s = session(1)
        s.perform(EditOp.SetField("name", FieldValue.Text("a")))
        s.perform(EditOp.SetField("name", FieldValue.Text("b")))
        s.perform(EditOp.SetField("agree", FieldValue.Checked(true)))
        assertEquals(mapOf("name" to FieldValue.Text("b"), "agree" to FieldValue.Checked(true)), s.fieldValues())
        assertTrue(s.isModified)
    }
}
