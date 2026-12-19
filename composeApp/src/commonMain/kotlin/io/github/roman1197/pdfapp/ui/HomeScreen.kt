package io.github.roman1197.pdfapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.roman1197.pdfapp.core.data.RecentFile
import io.github.roman1197.pdfapp.core.files.PickedFile
import io.github.roman1197.pdfapp.core.pdf.PendingRecovery
import io.github.roman1197.pdfapp.core.pdf.SaveResult
import io.github.roman1197.pdfapp.platform.PlatformServices
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    services: PlatformServices,
    busy: Boolean,
    onOpen: (PickedFile) -> Unit,
    onSignatures: () -> Unit,
    onPhotos: () -> Unit,
    onScan: () -> Unit,
    onSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var recents by remember { mutableStateOf<List<RecentFile>>(emptyList()) }
    var recoveries by remember { mutableStateOf<List<PendingRecovery>>(emptyList()) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        recents = services.recentFiles()
        recoveries = services.pendingRecoveries()
    }

    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogo(36.dp)
            Spacer(Modifier.width(10.dp))
            Text("PDF App", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            if (busy) CircularProgressIndicator(modifier = Modifier.height(24.dp))
            TextButton(onClick = onSettings) { Text("Settings") }
        }

        for (entry in recoveries) {
            RecoveryCard(
                entry = entry,
                onRestore = {
                    scope.launch {
                        notice = when (val r = services.restore(entry)) {
                            is SaveResult.OriginalRestored -> "${entry.original.displayName} was restored."
                            is SaveResult.BackupKept -> "Still couldn't restore ${entry.original.displayName}. The backup is kept."
                            else -> r.toString()
                        }
                        recoveries = services.pendingRecoveries()
                    }
                },
                onDiscard = {
                    scope.launch {
                        services.discardRecovery(entry)
                        recoveries = services.pendingRecoveries()
                    }
                },
            )
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

        Button(
            onClick = {
                scope.launch {
                    try {
                        services.pickPdf()?.let(onOpen)
                    } catch (e: UnsupportedOperationException) {
                        notice = e.message
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Open PDF") }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onPhotos, enabled = !busy, modifier = Modifier.weight(1f).height(56.dp)) {
                Text("Photos to PDF")
            }
            OutlinedButton(onClick = onScan, enabled = !busy, modifier = Modifier.weight(1f).height(56.dp)) {
                Text("Scan")
            }
        }
        OutlinedButton(onClick = onSignatures, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text("My signatures")
        }

        Spacer(Modifier.height(8.dp))
        Text("Recent", style = MaterialTheme.typography.titleMedium)
        if (recents.isEmpty()) {
            Text(
                "Files you open appear here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
            items(recents, key = { it.uri }) { file ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clickable(enabled = !busy) { onOpen(PickedFile(file.uri, file.displayName)) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(file.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${file.pageCount} pages",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = {
                        scope.launch {
                            services.forgetRecent(file.uri)
                            recents = services.recentFiles()
                        }
                    }) { Text("Remove") }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun RecoveryCard(entry: PendingRecovery, onRestore: () -> Unit, onDiscard: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Saving over ${entry.original.displayName} didn't finish. The original is backed up.",
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRestore) { Text("Restore original") }
                TextButton(onClick = onDiscard) { Text("Delete backup") }
            }
        }
    }
}
