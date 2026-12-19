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

@Composable
fun EditorScreen(services: PlatformServices, state: EditorState, onClose: () -> Unit) {
    val document = state.document
    val pages = state.session.pages.pages
    val cache = remember(document) { PageCache(document) }
    val thumbs = remember(document) { PageCache(document, maxEntries = 64) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var zoom by remember { mutableFloatStateOf(1f) }
    var showPages by remember { mutableStateOf(false) }
    var saveMenu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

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

    fun save(overwrite: Boolean) {
        scope.launch {
            saving = true
            try {
                if (overwrite) {
                    handle(services.overwrite(document, state.session.ops, flattenForms = false))
                } else {
                    val name = SavePolicy.suggestedName(document.file.displayName, EditKind.Edited)
                    val dest = services.createDocument(name) ?: return@launch
                    handle(services.saveAs(document, state.session.ops, flattenForms = false, to = dest))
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
        }
        HorizontalDivider()

        // Pages
        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                .pointerInput(Unit) {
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
                        PageImage(
                            cache = cache,
                            page = page.id,
                            widthPx = pageWidthPx,
                            modifier = Modifier.fillMaxWidth().aspectRatio(size.width / size.height),
                        )
                    }
                }
            }
        }

        HorizontalDivider()
        // Bottom bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { showPages = true }) { Text("Pages (${pages.size})") }
            if (zoom > 1f) TextButton(onClick = { zoom = 1f }) { Text("Fit width") }
            Box {
                TextButton(onClick = { saveMenu = true }, enabled = !saving) { Text("Save") }
                DropdownMenu(expanded = saveMenu, onDismissRequest = { saveMenu = false }) {
                    DropdownMenuItem(text = { Text("Save a copy…") }, onClick = { saveMenu = false; save(false) })
                    if (document.canOverwrite) {
                        DropdownMenuItem(text = { Text("Overwrite original") }, onClick = { saveMenu = false; save(true) })
                    }
                }
            }
        }
    }

    if (showPages) {
        PageGrid(
            pages = pages.map { it.id to it.box.displaySize.let { s -> s.width / s.height } },
            cache = thumbs,
            onPick = { index ->
                showPages = false
                scope.launch { listState.scrollToItem(index) }
            },
            onDismiss = { showPages = false },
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
private fun PageImage(cache: PageCache, page: PageId, widthPx: Int, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, page, widthPx) {
        value = runCatching { cache.get(page, widthPx) }.getOrNull()
    }
    Box(modifier.background(Color.White), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b == null) {
            CircularProgressIndicator()
        } else {
            Image(bitmap = b, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun PageGrid(
    pages: List<Pair<PageId, Float>>,
    cache: PageCache,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Pages", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            val thumbPx = with(LocalDensity.current) { 112.dp.roundToPx() }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(112.dp),
                modifier = Modifier.fillMaxSize().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(pages, key = { _, p -> p.first.value }) { index, (id, ratio) ->
                    Column(
                        Modifier.clickable { onPick(index) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        PageImage(
                            cache = cache,
                            page = id,
                            widthPx = thumbPx,
                            modifier = Modifier.fillMaxWidth().aspectRatio(ratio)
                                .border(1.dp, MaterialTheme.colorScheme.outline),
                        )
                        Text("${index + 1}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
