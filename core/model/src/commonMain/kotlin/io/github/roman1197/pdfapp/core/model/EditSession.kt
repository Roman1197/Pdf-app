package io.github.roman1197.pdfapp.core.model

/**
 * The editing state of one open document: the pages as opened, the list of ops, and undo/redo.
 *
 * Ops are validated against the current pages when they are added, so the list handed to the
 * engine on Save always refers to pages that exist.
 */
class EditSession(val opened: DocumentPages) {
    private val done = ArrayList<EditOp>()
    private val undone = ArrayList<EditOp>()

    /** Ops in the order they were made; what the engine applies on Save. */
    val ops: List<EditOp> get() = done.toList()

    /** The pages as they stand after all ops. */
    var pages: DocumentPages = opened
        private set

    val canUndo: Boolean get() = done.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()
    val isModified: Boolean get() = done.isNotEmpty()

    /** A fresh ID for a page about to be inserted. */
    fun newPageId(): PageId = pages.nextPageId()

    fun perform(op: EditOp) {
        val page = op.targetPage
        if (page != null && op !is EditOp.InsertBlankPage) {
            require(page in pages) { "Op refers to page $page, which is not in the document: $op" }
        }
        pages = pages.apply(op)
        done += op
        undone.clear()
    }

    fun undo(): EditOp? {
        val op = done.removeLastOrNull() ?: return null
        undone += op
        pages = replay()
        return op
    }

    fun redo(): EditOp? {
        val op = undone.removeLastOrNull() ?: return null
        pages = pages.apply(op)
        done += op
        return op
    }

    /** Ops drawn on [page], for the overlay layer. */
    fun opsOn(page: PageId): List<EditOp> = done.filter {
        (it is EditOp.PlaceImage && it.page == page) || (it is EditOp.AddText && it.page == page)
    }

    /** Current form values: the last SetField per field wins. */
    fun fieldValues(): Map<String, FieldValue> =
        done.filterIsInstance<EditOp.SetField>().associate { it.name to it.value }

    private fun replay(): DocumentPages = done.fold(opened) { acc, op -> acc.apply(op) }
}
