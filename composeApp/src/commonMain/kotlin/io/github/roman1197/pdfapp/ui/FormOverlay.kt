package io.github.roman1197.pdfapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.roman1197.pdfapp.core.model.EditOp
import io.github.roman1197.pdfapp.core.model.FieldType
import io.github.roman1197.pdfapp.core.model.FieldValue
import io.github.roman1197.pdfapp.core.model.FieldWidget
import io.github.roman1197.pdfapp.core.model.FormField
import io.github.roman1197.pdfapp.core.model.PageTransform
import kotlin.math.roundToInt

private val FieldFill = Color(0xFFE8F0FE)
private val FieldBorder = Color(0xFF2F6FEB)

/** The value the person sees: their latest edit, else what the file had. */
fun EditorState.valueOf(field: FormField): FieldValue? = session.fieldValues()[field.name] ?: field.value

/**
 * Editable controls over the form widgets on one page.
 * @param focusTarget the field name that Previous/Next asked to focus, or null.
 * @param onSignatureField called when the person taps an empty signature field.
 */
@Composable
fun FormOverlay(
    state: EditorState,
    fields: List<FormField>,
    widgetsOnPage: List<Pair<FormField, FieldWidget>>,
    transform: PageTransform,
    focusTarget: String?,
    onFocused: (String) -> Unit,
    onSignatureField: (FieldWidget) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val density = LocalDensity.current
    for ((field, widget) in widgetsOnPage) {
        val r = transform.toScreen(widget.rect)
        val w = with(density) { r.width.toDp() }
        val h = with(density) { r.height.toDp() }
        val base = Modifier
            .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
            .size(w, h)
        val current = state.valueOf(field)
        when (field.type) {
            FieldType.Text -> TextFieldControl(
                state, field, (current as? FieldValue.Text)?.value ?: "", base,
                fontSizePx = (r.height * 0.6f).coerceIn(8f, 64f),
                requestFocus = focusTarget == field.name,
                onFocused = { onFocused(field.name) },
            )
            FieldType.CheckBox -> {
                val checked = (current as? FieldValue.Checked)?.checked == true
                Box(
                    base.background(FieldFill).border(1.dp, FieldBorder)
                        .clickable(enabled = !field.readOnly) { state.perform(EditOp.SetField(field.name, FieldValue.Checked(!checked))) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) Text("✓", color = Color.Black, style = TextStyle(fontSize = with(density) { (r.height * 0.8f).toSp() }))
                }
            }
            FieldType.RadioGroup -> {
                val on = widget.onValue
                val selected = on != null && (current as? FieldValue.Radio)?.option == on
                Box(
                    base.background(FieldFill, CircleShape).border(1.dp, FieldBorder, CircleShape)
                        .clickable(enabled = !field.readOnly && on != null) { state.perform(EditOp.SetField(field.name, FieldValue.Radio(on))) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Box(Modifier.fillMaxSize().padding(h / 4).background(Color.Black, CircleShape))
                }
            }
            FieldType.Choice -> {
                var open by remember { mutableStateOf(false) }
                val selected = (current as? FieldValue.Choice)?.selected?.firstOrNull() ?: ""
                Box(base.background(FieldFill).border(1.dp, FieldBorder).clickable(enabled = !field.readOnly) { open = true }) {
                    Text(
                        "$selected ▾",
                        style = TextStyle(fontSize = with(density) { (r.height * 0.6f).coerceIn(8f, 64f).toSp() }),
                        modifier = Modifier.padding(horizontal = 2.dp),
                        maxLines = 1,
                    )
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        for (option in field.options) {
                            DropdownMenuItem(text = { Text(option) }, onClick = {
                                open = false
                                state.perform(EditOp.SetField(field.name, FieldValue.Choice(listOf(option))))
                            })
                        }
                    }
                }
            }
            FieldType.Signature -> Box(
                base.background(Color(0x33FFC107)).border(1.dp, Color(0xFFFFA000)).clickable { onSignatureField(widget) },
                contentAlignment = Alignment.Center,
            ) {
                Text("Sign here", color = Color(0xFF8A5A00), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TextFieldControl(
    state: EditorState,
    field: FormField,
    committed: String,
    modifier: Modifier,
    fontSizePx: Float,
    requestFocus: Boolean,
    onFocused: () -> Unit,
) {
    val density = LocalDensity.current
    var text by remember(field.name, committed) { mutableStateOf(committed) }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun commit() {
        if (text != committed) state.perform(EditOp.SetField(field.name, FieldValue.Text(text)))
    }
    LaunchedEffect(requestFocus) { if (requestFocus) runCatching { focus.requestFocus() } }
    BasicTextField(
        value = text,
        onValueChange = { text = it },
        enabled = !field.readOnly,
        singleLine = true,
        textStyle = TextStyle(fontSize = with(density) { fontSizePx.toSp() }, color = Color.Black),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = modifier
            .background(if (focused) Color.White else FieldFill)
            .border(if (focused) 2.dp else 1.dp, FieldBorder)
            .padding(horizontal = 2.dp)
            .focusRequester(focus)
            .onFocusChanged {
                if (focused && !it.isFocused) commit()
                focused = it.isFocused
                if (it.isFocused) onFocused()
            },
    )
}
