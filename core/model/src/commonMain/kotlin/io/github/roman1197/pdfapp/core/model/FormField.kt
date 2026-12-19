package io.github.roman1197.pdfapp.core.model

enum class FieldType { Text, CheckBox, RadioGroup, Choice, Signature }

sealed interface FieldValue {
    data class Text(val value: String) : FieldValue
    data class Checked(val checked: Boolean) : FieldValue
    /** The export value of the selected radio button, or null for none. */
    data class Radio(val option: String?) : FieldValue
    data class Choice(val selected: List<String>) : FieldValue
}

/**
 * One visible widget of a field. A field can have several widgets, on several pages.
 * [onValue] is the widget's "on" state for checkboxes and radio buttons (the export value).
 */
data class FieldWidget(val page: PageId, val rect: RectPt, val onValue: String? = null)

data class FormField(
    /** Fully qualified name; unique in the document and stable across page edits. */
    val name: String,
    val type: FieldType,
    val widgets: List<FieldWidget>,
    val value: FieldValue?,
    val options: List<String> = emptyList(),
    val readOnly: Boolean = false,
    val required: Boolean = false,
)
