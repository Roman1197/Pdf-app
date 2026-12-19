package io.github.roman1197.pdfapp.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.roman1197.pdfapp.core.files.PickedFile
import io.github.roman1197.pdfapp.core.pdf.PageOptions
import io.github.roman1197.pdfapp.core.pdf.PageSizeOption
import io.github.roman1197.pdfapp.platform.PhotoPage
import io.github.roman1197.pdfapp.platform.PlatformServices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun PhotosToPdfScreen(services: PlatformServices, onClose: () -> Unit, onCreated: (PickedFile) -> Unit) {
    val scope = rememberCoroutineScope()
    val photos = remember { mutableStateListOf<PhotoPage>() }
    var size by remember { mutableStateOf(PageSizeOption.A4) }
    var quality by remember { mutableStateOf(80) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun addPhotos() {
        photos.addAll(services.pickPhotos().map { PhotoPage(it) })
    }
    LaunchedEffect(Unit) { addPhotos() }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("‹ Back") }
                Text("Photos to PDF", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (working) CircularProgressIndicator(Modifier.padding(4.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Page")
                listOf(PageSizeOption.A4 to "A4", PageSizeOption.Letter to "Letter", PageSizeOption.FitImage to "Fit photo").forEach { (o, label) ->
                    FilterChip(selected = size == o, onClick = { size = o }, label = { Text(label) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Quality")
                listOf(92 to "High", 80 to "Normal", 60 to "Small file").forEach { (q, label) ->
                    FilterChip(selected = quality == q, onClick = { quality = q }, label = { Text(label) })
                }
            }
            if (photos.isEmpty()) {
                Text("No photos yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(120.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(photos, key = { i, p -> "${p.photo.uri}#$i" }) { index, page ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        // null = still loading, Unreadable = could not decode, so show a tile rather than spin forever.
                        val thumb by produceState<ThumbState>(ThumbState.Loading, page.photo.uri) {
                            value = runCatching { services.thumbnail(page.photo, 360) }.getOrNull()
                                ?.let { ThumbState.Ready(it) } ?: ThumbState.Unreadable
                        }
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(0.75f).background(Color.White)
                                .border(1.dp, MaterialTheme.colorScheme.outline),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (val t = thumb) {
                                is ThumbState.Ready -> Image(
                                    t.bitmap, null, contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(4.dp)
                                        .graphicsLayer { rotationZ = page.quarterTurns * 90f },
                                )
                                ThumbState.Unreadable -> Text("Can't preview", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(4.dp))
                                ThumbState.Loading -> CircularProgressIndicator()
                            }
                        }
                        Text("${index + 1}", style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = {
                                if (index > 0) photos.add(index - 1, photos.removeAt(index))
                            }, enabled = index > 0) { Text("◀") }
                            TextButton(onClick = { photos[index] = page.copy(quarterTurns = (page.quarterTurns + 1) % 4) }) { Text("↻") }
                            TextButton(onClick = {
                                if (index < photos.lastIndex) photos.add(index + 1, photos.removeAt(index))
                            }, enabled = index < photos.lastIndex) { Text("▶") }
                            TextButton(onClick = { photos.removeAt(index) }) { Text("✕") }
                        }
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope.launch { addPhotos() } }, enabled = !working) { Text("Add photos") }
                Button(
                    onClick = {
                        scope.launch {
                            working = true
                            error = null
                            try {
                                val file = services.photosToPdf(photos.toList(), PageOptions(size, quality), "Photos")
                                onCreated(file)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = "Couldn't create the PDF: ${e.message ?: e::class.simpleName}"
                            } finally {
                                working = false
                            }
                        }
                    },
                    enabled = photos.isNotEmpty() && !working,
                    modifier = Modifier.weight(1f),
                ) { Text("Create PDF (${photos.size} pages)") }
            }
        }
    }
}

private sealed interface ThumbState {
    data object Loading : ThumbState
    data object Unreadable : ThumbState
    data class Ready(val bitmap: ImageBitmap) : ThumbState
}
