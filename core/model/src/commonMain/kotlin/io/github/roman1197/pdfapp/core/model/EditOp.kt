package io.github.roman1197.pdfapp.core.model

/** PNG bytes compared by content, so ops stay comparable in tests and undo. */
class PngImage(val bytes: ByteArray) {
    override fun equals(other: Any?) = other is PngImage && other.bytes.contentEquals(bytes)
    override fun hashCode() = bytes.contentHashCode()
    override fun toString() = "PngImage(${bytes.size} bytes)"
}

data class TextStyle(
    val sizePt: Float = 12f,
    val colorArgb: Long = 0xFF000000,
)

/**
 * One edit. The PDF itself is not touched while editing; the engine applies the whole list on Save.
 * Every page reference is a [PageId], so ops stay attached to the right page whatever pages are
 * moved, deleted or inserted before them.
 */
sealed interface EditOp {
    data class PlaceImage(val page: PageId, val placement: StampPlacement, val image: PngImage) : EditOp

    /** [at] is the text's baseline start in user space. */
    data class AddText(val page: PageId, val at: PointPt, val text: String, val style: TextStyle) : EditOp

    /** Form fields have their own stable identity: the fully qualified field name. */
    data class SetField(val name: String, val value: FieldValue) : EditOp

    /** Extra clockwise rotation; must be a multiple of 90. */
    data class RotatePage(val page: PageId, val degrees: Int) : EditOp {
        init {
            require(degrees % 90 == 0) { "Page rotation must be a multiple of 90" }
        }
    }

    data class DeletePage(val page: PageId) : EditOp

    /** Move the page so that it ends up at position [toIndex] (0-based) in the new order. */
    data class MovePage(val page: PageId, val toIndex: Int) : EditOp

    data class InsertBlankPage(val page: PageId, val atIndex: Int, val size: SizePt) : EditOp
}

/** Pages after applying the page-structure ops; other ops leave pages unchanged. */
fun DocumentPages.apply(op: EditOp): DocumentPages = when (op) {
    is EditOp.RotatePage -> rotate(op.page, op.degrees)
    is EditOp.DeletePage -> delete(op.page)
    is EditOp.MovePage -> move(op.page, op.toIndex)
    is EditOp.InsertBlankPage -> insertBlank(op.page, op.atIndex, op.size)
    is EditOp.PlaceImage, is EditOp.AddText, is EditOp.SetField -> this
}

/** The page an op draws on, if any. */
val EditOp.targetPage: PageId?
    get() = when (this) {
        is EditOp.PlaceImage -> page
        is EditOp.AddText -> page
        is EditOp.RotatePage -> page
        is EditOp.DeletePage -> page
        is EditOp.MovePage -> page
        is EditOp.InsertBlankPage -> page
        is EditOp.SetField -> null
    }
