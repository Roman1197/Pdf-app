package io.github.roman1197.pdfapp.core.model

/**
 * A page's identity for the whole editing session.
 *
 * Every page gets an ID when the document is opened (and every inserted page gets a new one).
 * Edits refer to pages by ID, never by number, so deleting or moving page 2 does not make a
 * signature placed on "page 5" jump to a different page, and undo/redo stay correct.
 */
data class PageId(val value: Long) {
    override fun toString() = "p$value"
}

/** Where the content of a page comes from. */
sealed interface PageSource {
    /** Page [index] (0-based) of the document that was opened. */
    data class Original(val index: Int) : PageSource

    /** A new blank page. */
    data class Blank(val size: SizePt) : PageSource
}

/** One page of the document as it currently stands in the editor. */
data class PageState(
    val id: PageId,
    val source: PageSource,
    val box: PageBox,
)

/**
 * The ordered pages of a document, keyed by stable [PageId]s.
 *
 * Immutable: every change returns a new instance, so undo is just keeping the old one.
 */
class DocumentPages private constructor(
    val pages: List<PageState>,
    private val nextId: Long,
) {
    val size: Int get() = pages.size
    val ids: List<PageId> get() = pages.map { it.id }

    fun indexOf(id: PageId): Int = pages.indexOfFirst { it.id == id }
    operator fun get(id: PageId): PageState =
        pages.firstOrNull { it.id == id } ?: throw NoSuchElementException("No page $id")
    operator fun contains(id: PageId): Boolean = indexOf(id) >= 0

    fun rotate(id: PageId, degrees: Int): DocumentPages =
        replace(id) { it.copy(box = it.box.rotatedBy(degrees)) }

    fun delete(id: PageId): DocumentPages {
        require(id in this) { "No page $id" }
        require(size > 1) { "A PDF must keep at least one page" }
        return DocumentPages(pages.filterNot { it.id == id }, nextId)
    }

    /** Moves the page so that it ends up at [toIndex] in the new order. */
    fun move(id: PageId, toIndex: Int): DocumentPages {
        val from = indexOf(id)
        require(from >= 0) { "No page $id" }
        require(toIndex in 0 until size) { "toIndex $toIndex out of 0..${size - 1}" }
        val list = pages.toMutableList()
        val page = list.removeAt(from)
        list.add(toIndex, page)
        return DocumentPages(list, nextId)
    }

    /** The ID the next inserted page should get; never reused within a session. */
    fun nextPageId(): PageId = PageId(nextId)

    /** Inserts a blank page with a fresh [id] (from [nextPageId]) at [atIndex]. */
    fun insertBlank(id: PageId, atIndex: Int, size: SizePt): DocumentPages {
        require(id.value >= nextId) { "Page ID $id was already used" }
        require(atIndex in 0..this.size) { "atIndex $atIndex out of 0..${this.size}" }
        val page = PageState(
            id = id,
            source = PageSource.Blank(size),
            box = PageBox(RectPt(0f, 0f, size.width, size.height)),
        )
        val list = pages.toMutableList().apply { add(atIndex, page) }
        return DocumentPages(list, id.value + 1)
    }

    private fun replace(id: PageId, f: (PageState) -> PageState): DocumentPages {
        val i = indexOf(id)
        require(i >= 0) { "No page $id" }
        return DocumentPages(pages.toMutableList().also { it[i] = f(it[i]) }, nextId)
    }

    companion object {
        /** Assigns IDs p0, p1, … to the pages of a freshly opened document, in file order. */
        fun open(boxes: List<PageBox>): DocumentPages {
            require(boxes.isNotEmpty()) { "A PDF has at least one page" }
            val pages = boxes.mapIndexed { i, box -> PageState(PageId(i.toLong()), PageSource.Original(i), box) }
            return DocumentPages(pages, boxes.size.toLong())
        }
    }
}
