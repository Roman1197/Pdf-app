package io.github.roman1197.pdfapp.ui.signatures

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.roman1197.pdfapp.core.signatures.HandwritingFonts
import io.github.roman1197.pdfapp.core.signatures.InkPoint
import io.github.roman1197.pdfapp.core.signatures.Signature
import io.github.roman1197.pdfapp.core.signatures.SignatureContent
import io.github.roman1197.pdfapp.core.signatures.SignatureKind
import io.github.roman1197.pdfapp.core.signatures.Stroke as InkStroke
import io.github.roman1197.pdfapp.platform.PlatformServices
import kotlinx.coroutines.launch
import kotlin.random.Random

@Composable
private fun SecureScreen(services: PlatformServices) {
    DisposableEffect(Unit) {
        services.setScreenSecure(true)
        onDispose { services.setScreenSecure(false) }
    }
}

/**
 * The saved signatures. With [onPick] it is a picker (from the Editor's Sign button); without it,
 * the library managed from Home.
 */
@Composable
fun SignatureLibraryScreen(
    services: PlatformServices,
    onClose: () -> Unit,
    onPick: ((Signature) -> Unit)? = null,
) {
    SecureScreen(services)
    val scope = rememberCoroutineScope()
    val renderer = rememberSignatureRenderer(services)
    var items by remember { mutableStateOf<List<Signature>>(emptyList()) }
    var creating by remember { mutableStateOf<SignatureKind?>(null) }
    var loaded by remember { mutableStateOf(false) }

    suspend fun reload() {
        items = services.signatureVault.list().sortedWith(compareByDescending<Signature> { it.isDefault }.thenBy { it.name })
        loaded = true
    }
    LaunchedEffect(Unit) { reload() }

    val kind = creating
    if (kind != null) {
        NewSignatureScreen(
            services = services,
            kind = kind,
            isFirst = items.none { it.kind == kind },
            onCancel = { creating = null },
            onSaved = { sig ->
                creating = null
                scope.launch {
                    reload()
                    // Coming from the Editor: use the new signature right away.
                    onPick?.invoke(sig)
                }
            },
        )
        return
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("‹ Back") }
                Text(
                    if (onPick != null) "Choose a signature" else "Signatures",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { creating = SignatureKind.Signature }) { Text("New signature") }
                OutlinedButton(onClick = { creating = SignatureKind.Initials }) { Text("New initials") }
            }
            if (loaded && items.isEmpty()) {
                Text(
                    "No signatures yet. They're stored encrypted on this phone only and aren't included in backups.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(items, key = { it.id }) { sig ->
                    val preview = remember(sig) { renderer.render(sig) }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = onPick != null) { onPick?.invoke(sig) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.width(140.dp).height(56.dp).background(Color.White)
                                .border(1.dp, MaterialTheme.colorScheme.outline),
                            contentAlignment = Alignment.Center,
                        ) {
                            preview?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(4.dp)) }
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(sig.name)
                            Text(
                                (if (sig.kind == SignatureKind.Initials) "Initials" else "Signature") +
                                    if (sig.isDefault) " · default" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (onPick == null) {
                            if (!sig.isDefault) {
                                TextButton(onClick = {
                                    scope.launch {
                                        items.filter { it.kind == sig.kind && it.isDefault }
                                            .forEach { services.signatureVault.save(it.copy(isDefault = false)) }
                                        services.signatureVault.save(sig.copy(isDefault = true))
                                        reload()
                                    }
                                }) { Text("Default") }
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    services.signatureVault.delete(sig.id)
                                    reload()
                                }
                            }) { Text("Delete") }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

private enum class SigTab { Draw, Photo, Type }

@Composable
fun NewSignatureScreen(
    services: PlatformServices,
    kind: SignatureKind,
    isFirst: Boolean,
    onCancel: () -> Unit,
    onSaved: (Signature) -> Unit,
) {
    SecureScreen(services)
    val scope = rememberCoroutineScope()
    val families = rememberHandwritingFamilies()
    var tab by remember { mutableStateOf(SigTab.Draw) }
    var ink by remember { mutableStateOf(InkBlue) }
    var name by remember { mutableStateOf(if (kind == SignatureKind.Initials) "Initials" else "My signature") }

    // Draw
    val strokes = remember { mutableStateListOf<List<InkPoint>>() }
    var current by remember { mutableStateOf<List<InkPoint>>(emptyList()) }
    var padW by remember { mutableIntStateOf(1) }
    var padH by remember { mutableIntStateOf(1) }
    // Photo
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var photoMessage by remember { mutableStateOf<String?>(null) }
    // Type
    var typed by remember { mutableStateOf("") }
    var styleId by remember { mutableStateOf(HandwritingFonts.styles.first().id) }

    fun content(): SignatureContent? = when (tab) {
        SigTab.Draw -> if (strokes.isEmpty()) null else
            SignatureContent.Drawn(strokes.map { InkStroke(it) }, padW.toFloat(), padH.toFloat())
        SigTab.Photo -> photo?.let { SignatureContent.Photo(it) }
        SigTab.Type -> if (typed.isBlank()) null else SignatureContent.Typed(typed.trim(), styleId)
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Text(
                    if (kind == SignatureKind.Initials) "New initials" else "New signature",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = content() != null,
                    onClick = {
                        val c = content() ?: return@Button
                        val sig = Signature(
                            id = Random.nextLong().toULong().toString(16),
                            name = name.ifBlank { "Signature" },
                            kind = kind,
                            content = c,
                            inkArgb = ink,
                            isDefault = isFirst,
                        )
                        scope.launch {
                            services.signatureVault.save(sig)
                            onSaved(sig)
                        }
                    },
                ) { Text("Save") }
            }
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                SigTab.entries.forEach { t -> Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.name) }) }
            }
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            if (tab != SigTab.Photo) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ink")
                    for (c in listOf(InkBlue, InkBlack)) {
                        Box(
                            Modifier.size(32.dp).background(Color(c), CircleShape)
                                .border(if (ink == c) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                .clickable { ink = c },
                        )
                    }
                }
            }

            when (tab) {
                SigTab.Draw -> {
                    Box(
                        Modifier.fillMaxWidth().height(220.dp).background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outline)
                            .onSizeChanged { padW = it.width; padH = it.height }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { o -> current = listOf(InkPoint(o.x, o.y)) },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val p = change.position
                                        current = current + InkPoint(p.x, p.y, change.pressure, change.uptimeMillis)
                                    },
                                    onDragEnd = { if (current.isNotEmpty()) strokes.add(current); current = emptyList() },
                                    onDragCancel = { current = emptyList() },
                                )
                            },
                    ) {
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                            val w = size.minDimension * 0.012f
                            for (s in strokes + listOf(current)) {
                                if (s.size < 2) continue
                                val path = Path().apply {
                                    moveTo(s[0].x, s[0].y)
                                    for (p in s.drop(1)) lineTo(p.x, p.y)
                                }
                                drawPath(path, Color(ink), style = Stroke(width = w * 2, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                            drawLine(Color.LightGray, androidx.compose.ui.geometry.Offset(24f, size.height * 0.75f),
                                androidx.compose.ui.geometry.Offset(size.width - 24f, size.height * 0.75f), strokeWidth = 2f)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }) { Text("Undo stroke") }
                        OutlinedButton(onClick = { strokes.clear() }) { Text("Clear") }
                    }
                    Text("Sign with your finger or a stylus above the line.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                SigTab.Photo -> {
                    Text(
                        "Sign on white paper with a dark pen, then take or pick a photo. The paper is removed automatically.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = {
                        scope.launch {
                            photoMessage = null
                            val png = services.importSignaturePhoto()
                            if (png == null) photoMessage = "No ink found in that photo." else photo = png
                        }
                    }) { Text(if (photo == null) "Choose photo" else "Choose another photo") }
                    photoMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    photo?.let { bytes ->
                        val bmp = remember(bytes) { services.decodeImage(bytes) }
                        Box(Modifier.fillMaxWidth().height(160.dp).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outline)) {
                            Image(bmp, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
                        }
                    }
                }

                SigTab.Type -> {
                    OutlinedTextField(value = typed, onValueChange = { typed = it }, label = { Text("Your name") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HandwritingFonts.styles.forEach { s ->
                            FilterChip(selected = styleId == s.id, onClick = { styleId = s.id }, label = { Text(s.label) })
                        }
                    }
                    val style = HandwritingFonts.style(styleId)
                    Box(Modifier.fillMaxWidth().height(120.dp).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outline),
                        contentAlignment = Alignment.Center) {
                        Text(
                            styledName(typed.ifBlank { "Roman · Роман · רומן" }, style, families),
                            style = TextStyle(fontSize = 40.sp, color = if (typed.isBlank()) Color.LightGray else Color(ink)),
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}
