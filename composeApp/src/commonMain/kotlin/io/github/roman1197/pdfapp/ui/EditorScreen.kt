package io.github.roman1197.pdfapp.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.roman1197.pdfapp.core.model.PageId
import io.github.roman1197.pdfapp.core.model.PointPt
import io.github.roman1197.pdfapp.core.model.PointPx
import androidx.compose.foundation.gestures.detectTapGestures
import io.github.roman1197.pdfapp.core.model.DocumentPages
import io.github.roman1197.pdfapp.core.model.PageSource
import io.github.roman1197.pdfapp.core.model.PageState
import io.github.roman1197.pdfapp.core.model.SizePt
import androidx.compose.foundation.layout.requiredSize
import io.github.roman1197.pdfapp.core.model.FieldType
import io.github.roman1197.pdfapp.core.model.FieldWidget
import io.github.roman1197.pdfapp.core.model.FormField
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import io.github.roman1197.pdfapp.core.model.EditOp
import io.github.roman1197.pdfapp.core.model.PageTransform
import io.github.roman1197.pdfapp.core.model.PngImage
import io.github.roman1197.pdfapp.core.model.RectPx
import io.github.roman1197.pdfapp.core.model.StampPlacement
import io.github.roman1197.pdfapp.core.signatures.Signature
import io.github.roman1197.pdfapp.core.signatures.SignatureKind
import io.github.roman1197.pdfapp.ui.signatures.SignatureLibraryScreen
import io.github.roman1197.pdfapp.ui.signatures.rememberSignatureRenderer
import kotlin.math.roundToInt
import io.github.roman1197.pdfapp.core.pdf.EditKind
import io.github.roman1197.pdfapp.core.pdf.SavePolicy
import io.github.roman1197.pdfapp.core.pdf.SaveResult
import io.github.roman1197.pdfapp.platform.OpenedDocument
import io.github.roman1197.pdfapp.platform.PlatformServices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Keeps the last few rendered pages so scrolling back is instant; 200-page files stay light. */
class PageCache(private val document: OpenedDocument, private val maxEntries: Int = 8) {
    private val mutex = Mutex()
    // Insertion-ordered; a hit is moved to the end, so the first key is the least recently used.
    private val cache = LinkedHashMap<Pair<PageId, Int>, ImageBitmap>()

    suspend fun get(page: PageId, widthPx: Int): ImageBitmap {
        // Render in steps so zooming doesn't re-render on every frame.
        val w = ((widthPx + 255) / 256 * 256).coerceIn(256, 3072)
        val key = page to w
        mutex.withLock {
            cache.remove(key)?.let { cache[key] = it; return it }
        }
        val bitmap = document.render(page, w)
        mutex.withLock {
            cache[key] = bitmap
            while (cache.size > maxEntries) cache.remove(cache.keys.first())
        }
        return bitmap
    }
}

/** A stamp being placed: position as fractions of the page, width as a fraction of page width. */
private class Pending(
    val page: PageId,
    val png: PngImage,
    val bitmap: ImageBitmap,
    cx: Float, cy: Float, w: Float,
) {
    var cx by mutableFloatStateOf(cx)
    var cy by mutableFloatStateOf(cy)
    var w by mutableFloatStateOf(w)
    val aspect: Float get() = bitmap.height.toFloat() / bitmap.width
}

@Composable
fun EditorScreen(services: PlatformServices, state: EditorState, onClose: () -> Unit) {
    val document = state.document
    @Suppress("UNUSED_VARIABLE") val version = state.version // recompose on edits
    val pages = state.session.pages.pages
    val cache = remember(document) { PageCache(document) }
    val thumbs = remember(document) { PageCache(document, maxEntries = 64) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val renderer = rememberSignatureRenderer(services)
    val stampBitmaps = remember(document) { HashMap<PngImage, ImageBitmap>() }
    var zoom by remember { mutableFloatStateOf(1f) }
    var showPages by remember { mutableStateOf(false) }
    var pickingSignature by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var saveMenu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var fields by remember(document) { mutableStateOf<List<FormField>>(emptyList()) }
    var formMode by remember { mutableStateOf(true) }
    var focusTarget by remember { mutableStateOf<String?>(null) }
    var signTarget by remember { mutableStateOf<Pair<PageId, FieldWidget>?>(null) }
    var askFlatten by remember { mutableStateOf<Boolean?>(null) } // overwrite? while asking
    var compress by remember { mutableStateOf(false) } // "smaller copy" chosen
    val focusManager = LocalFocusManager.current
    var textTool by remember { mutableStateOf<String?>(null) } // "text" or "date" while waiting for a tap
    var textDraft by remember { mutableStateOf<Pair<PageId, PointPt>?>(null) }

    LaunchedEffect(document) {
        fields = runCatching { document.formFields() }.getOrDefault(emptyList())
    }
    val pageOrder = pages.withIndex().associate { (i, p) -> p.id to i }
    val fillable = fields
        .filter { it.type == FieldType.Text && !it.readOnly && it.widgets.any { w -> w.page in pageOrder } }
        .sortedWith(compareBy<FormField>({ pageOrder[it.widgets.first().page] ?: 0 }, { -it.widgets.first().rect.top }, { it.widgets.first().rect.left }))

    fun jumpToField(delta: Int) {
        if (fillable.isEmpty()) return
        val i = fillable.indexOfFirst { it.name == focusTarget }
        val next = fillable[((if (i < 0) -1 else i) + delta).mod(fillable.size)]
        focusTarget = next.name
        pageOrder[next.widgets.first().page]?.let { scope.launch { listState.animateScrollToItem(it) } }
    }

    fun bitmapOf(png: PngImage): ImageBitmap = stampBitmaps.getOrPut(png) { services.decodeImage(png.bytes) }

    fun handle(result: SaveResult) {
        when (result) {
            is SaveResult.Saved -> {
                message = "Saved as ${result.destination.displayName}"
                services.share(result.destination)
            }
            is SaveResult.NotSaved -> message = "Not saved: ${result.reason}"
            is SaveResult.OriginalRestored -> message = "Saving failed (${result.reason}). The original is unchanged."
            is SaveResult.BackupKept -> message = "Saving failed and the original couldn't be put back. " +
                "It is kept safe; restore it from the Home screen."
        }
    }

    fun save(overwrite: Boolean, flatten: Boolean = false) {
        focusManager.clearFocus() // commits the field being typed in
        scope.launch {
            saving = true
            try {
                if (overwrite) {
                    handle(services.overwrite(document, state.session.ops, flattenForms = flatten))
                } else {
                    val ops = state.session.ops
                    val kind = when {
                        ops.any { it is EditOp.PlaceImage } -> EditKind.Signed
                        ops.any { it is EditOp.SetField } -> EditKind.Filled
                        else -> EditKind.Edited
                    }
                    val name = SavePolicy.suggestedName(document.file.displayName, kind)
                    val dest = services.createDocument(name) ?: return@launch
                    handle(services.saveAs(document, state.session.ops, flattenForms = flatten, to = dest, compressImages = compress))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Not saved: ${e.message ?: e::class.simpleName}"
            } finally {
                saving = false
            }
        }
    }

    fun startPlacing(sig: Signature) {
        val bitmap = renderer.render(sig) ?: return
        val png = PngImage(services.encodePng(bitmap))
        stampBitmaps[png] = bitmap
        val target = signTarget
        signTarget = null
        if (target != null && target.first in state.session.pages) {
            // Fit the signature inside the signature field the person tapped.
            val box = state.session.pages[target.first].box
            val size = box.displaySize
            val r = PageTransform(box, 1f).toScreen(target.second.rect)
            val aspect = bitmap.height.toFloat() / bitmap.width
            val wPt = if (r.height / r.width < aspect) r.height / aspect else r.width
            pending = Pending(
                target.first, png, bitmap,
                cx = (r.left + r.right) / 2 / size.width,
                cy = (r.top + r.bottom) / 2 / size.height,
                w = wPt * 0.95f / size.width,
            )
            return
        }
        val page = pages.getOrNull(listState.firstVisibleItemIndex) ?: pages.first()
        val width = if (sig.kind == SignatureKind.Initials) 0.15f else 0.35f
        pending = Pending(page.id, png, bitmap, cx = 0.5f, cy = 0.5f, w = width)
    }

    fun requestSave(overwrite: Boolean) {
        if (fields.isNotEmpty()) askFlatten = overwrite else save(overwrite)
    }

    fun place() {
        val p = pending ?: return
        val box = state.session.pages[p.page].box
        val size = box.displaySize
        // Overlay in page points (scale 1): fractions × displayed size.
        val t = PageTransform(box, 1f)
        val wPt = p.w * size.width
        val hPt = wPt * p.aspect
        val cxPt = p.cx * size.width
        val cyPt = p.cy * size.height
        val rect = RectPx(cxPt - wPt / 2, cyPt - hPt / 2, cxPt + wPt / 2, cyPt + hPt / 2)
        state.perform(EditOp.PlaceImage(p.page, StampPlacement.fromScreen(t, rect), p.png))
        pending = null
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        // Top bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onClose) { Text("‹ Back") }
            Text(
                document.file.displayName,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            if (saving) CircularProgressIndicator(modifier = Modifier.padding(8.dp))
            TextButton(onClick = { state.undo() }, enabled = state.session.canUndo && pending == null) { Text("Undo") }
            TextButton(onClick = { state.redo() }, enabled = state.session.canRedo && pending == null) { Text("Redo") }
        }
        HorizontalDivider()

        // Pages
        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                .pointerInput(pending == null) {
                    if (pending != null) return@pointerInput // two fingers resize the stamp instead
                    // Two-finger pinch zooms; one finger scrolls as usual.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                zoom = (zoom * event.calculateZoom()).coerceIn(1f, 4f)
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
        ) {
            val pageWidth = maxWidth * zoom
            val pageWidthPx = with(LocalDensity.current) { pageWidth.roundToPx() }
            Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState(), enabled = zoom > 1f)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.width(pageWidth).fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(pages, key = { _, p -> p.id.value }) { _, page ->
                        val size = page.box.displaySize
                        val scale0 = pageWidthPx / size.width
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(size.width / size.height)
                                .pointerInput(textTool, page.id, page.box) {
                                    if (textTool == null) return@pointerInput
                                    detectTapGestures { o ->
                                        textDraft = page.id to PageTransform(page.box, scale0).toPdf(PointPx(o.x, o.y))
                                    }
                                },
                        ) {
                            PageImage(cache = cache, page = page, opened = state.session.opened, widthPx = pageWidthPx, modifier = Modifier.fillMaxSize())
                            val scale = pageWidthPx / size.width
                            val t = PageTransform(page.box, scale)
                            // Stamps already placed on this page.
                            for (op in state.session.opsOn(page.id)) {
                                if (op !is EditOp.PlaceImage) continue
                                val c = t.toScreen(op.placement.center)
                                val w = op.placement.size.width * scale
                                val h = op.placement.size.height * scale
                                StampImage(bitmapOf(op.image), c.x - w / 2, c.y - h / 2, w, h, op.placement.rotationCw)
                            }
                            for (op in state.session.opsOn(page.id)) {
                                if (op !is EditOp.AddText) continue
                                val at = t.toScreen(op.at)
                                val fontPx = op.style.sizePt * scale
                                val density = LocalDensity.current
                                Text(
                                    op.text,
                                    style = androidx.compose.ui.text.TextStyle(
                                        fontSize = with(density) { fontPx.toSp() },
                                        color = Color(op.style.colorArgb),
                                    ),
                                    softWrap = false,
                                    modifier = Modifier.offset { IntOffset(at.x.roundToInt(), (at.y - fontPx * 1.05f).roundToInt()) },
                                )
                            }
                            if (formMode && fields.isNotEmpty() && pending == null) {
                                FormOverlay(
                                    state = state,
                                    fields = fields,
                                    widgetsOnPage = fields.flatMap { f -> f.widgets.filter { it.page == page.id }.map { f to it } },
                                    transform = t,
                                    focusTarget = focusTarget,
                                    onFocused = { focusTarget = it },
                                    onSignatureField = { w ->
                                        signTarget = page.id to w
                                        pickingSignature = true
                                    },
                                )
                            }
                            val p = pending
                            if (p != null && p.page == page.id) {
                                val pagePxH = pageWidthPx * size.height / size.width
                                val w = p.w * pageWidthPx
                                val h = w * p.aspect
                                StampImage(
                                    p.bitmap, p.cx * pageWidthPx - w / 2, p.cy * pagePxH - h / 2, w, h, 0f,
                                    modifier = Modifier
                                        .border(2.dp, MaterialTheme.colorScheme.primary)
                                        .pointerInput(p) {
                                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                                p.w = (p.w * gestureZoom).coerceIn(0.05f, 1f)
                                                p.cx = (p.cx + pan.x / pageWidthPx).coerceIn(0f, 1f)
                                                p.cy = (p.cy + pan.y / pagePxH).coerceIn(0f, 1f)
                                            }
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider()
        if (formMode && fillable.isNotEmpty() && pending == null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { jumpToField(-1) }) { Text("‹ Previous field") }
                TextButton(onClick = { focusManager.clearFocus() }) { Text("Done") }
                TextButton(onClick = { jumpToField(1) }) { Text("Next field ›") }
            }
        }
        // Bottom bar
        val p = pending
        if (p != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { pending = null }) { Text("Cancel") }
                TextButton(onClick = { p.w = (p.w * 0.85f).coerceAtLeast(0.05f) }) { Text("Smaller") }
                TextButton(onClick = { p.w = (p.w * 1.15f).coerceAtMost(1f) }) { Text("Bigger") }
                Button(onClick = { place() }) { Text("Place") }
            }
            Text(
                "Drag the signature into place; pinch it or use Bigger/Smaller to resize.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { signTarget = null; pickingSignature = true }) { Text("Sign") }
                TextButton(onClick = { textTool = if (textTool == "text") null else "text" }) {
                    Text(if (textTool == "text") "Tap page…" else "Text")
                }
                TextButton(onClick = { textTool = if (textTool == "date") null else "date" }) {
                    Text(if (textTool == "date") "Tap page…" else "Date")
                }
                if (fields.isNotEmpty()) {
                    TextButton(onClick = { formMode = !formMode }) { Text(if (formMode) "Hide form" else "Form") }
                }
                TextButton(onClick = { showPages = true }) { Text("Pages (${pages.size})") }
                if (zoom > 1f) TextButton(onClick = { zoom = 1f }) { Text("Fit") }
                Box {
                    TextButton(onClick = { saveMenu = true }, enabled = !saving) { Text("Save") }
                    DropdownMenu(expanded = saveMenu, onDismissRequest = { saveMenu = false }) {
                        DropdownMenuItem(text = { Text("Save a copy…") }, onClick = { saveMenu = false; compress = false; requestSave(false) })
                        DropdownMenuItem(text = { Text("Save a smaller copy…") }, onClick = { saveMenu = false; compress = true; requestSave(false) })
                        if (document.canOverwrite) {
                            DropdownMenuItem(text = { Text("Overwrite original") }, onClick = { saveMenu = false; requestSave(true) })
                        }
                    }
                }
            }
        }
    }

    if (showPages) {
        PageGrid(
            state = state,
            cache = thumbs,
            onPick = { index ->
                showPages = false
                scope.launch { listState.scrollToItem(index) }
            },
            onDismiss = { showPages = false },
        )
    }

    if (pickingSignature) {
        SignatureLibraryScreen(
            services = services,
            onClose = { pickingSignature = false },
            onPick = { sig ->
                pickingSignature = false
                startPlacing(sig)
            },
        )
    }

    textDraft?.let { (pageId, at) ->
        TextDialog(
            initial = if (textTool == "date") services.today() else "",
            onDismiss = { textDraft = null },
            onAdd = { text, sizePt ->
                textDraft = null
                textTool = null
                state.perform(EditOp.AddText(pageId, at, text, io.github.roman1197.pdfapp.core.model.TextStyle(sizePt = sizePt)))
            },
        )
    }

    askFlatten?.let { overwrite ->
        AlertDialog(
            onDismissRequest = { askFlatten = null },
            title = { Text("Save the form") },
            text = { Text("Keep the fields editable, or flatten them so the values become part of the page and can't be changed?") },
            confirmButton = { TextButton(onClick = { askFlatten = null; save(overwrite, flatten = false) }) { Text("Keep editable") } },
            dismissButton = { TextButton(onClick = { askFlatten = null; save(overwrite, flatten = true) }) { Text("Flatten") } },
        )
    }

    message?.let {
        AlertDialog(
            onDismissRequest = { message = null },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } },
            text = { Text(it) },
        )
    }
}

@Composable
private fun StampImage(
    bitmap: ImageBitmap,
    leftPx: Float,
    topPx: Float,
    widthPx: Float,
    heightPx: Float,
    rotationCw: Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    Image(
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = Modifier
            .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
            .size(with(density) { widthPx.toDp() }, with(density) { heightPx.toDp() })
            .graphicsLayer { rotationZ = rotationCw }
            .then(modifier),
    )
}

/**
 * A page as it currently stands: the original page rendered, turned by any rotation added in the
 * editor; inserted pages are blank.
 */
@Composable
private fun PageImage(cache: PageCache, page: PageState, opened: DocumentPages, widthPx: Int, modifier: Modifier) {
    val original = if (page.id in opened) opened[page.id].box.rotation else null
    Box(modifier.background(Color.White), contentAlignment = Alignment.Center) {
        if (page.source !is PageSource.Original || original == null) return@Box
        val delta = ((page.box.rotation.degrees - original.degrees) % 360 + 360) % 360
        val swap = delta == 90 || delta == 270
        // Render at the width the unrotated page will have on screen.
        val renderWidth = if (swap) (widthPx * page.box.displaySize.width / page.box.displaySize.height).toInt() else widthPx
        val bitmap by produceState<ImageBitmap?>(null, page.id, renderWidth) {
            value = runCatching { cache.get(page.id, renderWidth) }.getOrNull()
        }
        val b = bitmap
        if (b == null) {
            CircularProgressIndicator()
        } else {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val w = if (swap) maxHeight else maxWidth
                val h = if (swap) maxWidth else maxHeight
                Image(
                    bitmap = b, contentDescription = null, contentScale = ContentScale.FillBounds,
                    modifier = Modifier.requiredSize(w, h).graphicsLayer { rotationZ = delta.toFloat() },
                )
            }
        }
    }
}

@Composable
private fun PageGrid(
    state: EditorState,
    cache: PageCache,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val pages = state.session.pages.pages
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Pages", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                TextButton(onClick = { state.undo() }, enabled = state.session.canUndo) { Text("Undo") }
                TextButton(onClick = {
                    val last = pages.last().box.displaySize
                    state.perform(EditOp.InsertBlankPage(state.session.newPageId(), pages.size, SizePt(last.width, last.height)))
                }) { Text("+ Blank page") }
                TextButton(onClick = onDismiss) { Text("Done") }
            }
            Text(
                "Tap a page to go to it. ↻ rotates, ◀ ▶ move, ✕ deletes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val thumbPx = with(LocalDensity.current) { 120.dp.roundToPx() }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(120.dp),
                modifier = Modifier.fillMaxSize().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(pages, key = { _, p -> p.id.value }) { index, page ->
                    val ratio = page.box.displaySize.let { it.width / it.height }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        PageImage(
                            cache = cache,
                            page = page,
                            opened = state.session.opened,
                            widthPx = thumbPx,
                            modifier = Modifier.fillMaxWidth().aspectRatio(ratio)
                                .border(1.dp, MaterialTheme.colorScheme.outline)
                                .clickable { onPick(index) },
                        )
                        Text("${index + 1}", style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = { state.perform(EditOp.MovePage(page.id, index - 1)) }, enabled = index > 0) { Text("◀") }
                            TextButton(onClick = { state.perform(EditOp.RotatePage(page.id, 90)) }) { Text("↻") }
                            TextButton(onClick = { state.perform(EditOp.MovePage(page.id, index + 1)) }, enabled = index < pages.lastIndex) { Text("▶") }
                            TextButton(onClick = { state.perform(EditOp.DeletePage(page.id)) }, enabled = pages.size > 1) { Text("✕") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextDialog(initial: String, onDismiss: () -> Unit, onAdd: (String, Float) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var sizePt by remember { mutableFloatStateOf(12f) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add text") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (s in listOf(10f, 12f, 16f, 24f)) {
                        androidx.compose.material3.FilterChip(
                            selected = sizePt == s, onClick = { sizePt = s }, label = { Text("${s.toInt()} pt") },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(text.trim(), sizePt) }, enabled = text.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
