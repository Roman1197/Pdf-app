package io.github.roman1197.pdfapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.roman1197.pdfapp.platform.PlatformServices
import kotlinx.coroutines.launch

const val SETTING_LOCK = "app_lock"
const val SETTING_THEME = "theme"

@Composable
fun SettingsScreen(services: PlatformServices, theme: AppTheme, onTheme: (AppTheme) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var lock by remember { mutableStateOf(services.setting(SETTING_LOCK) == "on") }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("‹ Back") }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("App lock")
                Text(
                    if (services.canAuthenticate) "Ask for fingerprint, face or screen lock when opening the app"
                    else "Set up a screen lock on this phone to use this",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = lock,
                enabled = services.canAuthenticate,
                onCheckedChange = { on ->
                    scope.launch {
                        // Confirm it works before turning it on, so nobody locks themselves out.
                        if (!on || services.authenticate("Turn on app lock")) {
                            lock = on
                            services.setSetting(SETTING_LOCK, if (on) "on" else null)
                        }
                    }
                },
            )
        }
        Text("Look")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTheme.entries.take(2).forEach { t -> FilterChip(selected = theme == t, onClick = { onTheme(t) }, label = { Text(t.label) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTheme.entries.drop(2).forEach { t -> FilterChip(selected = theme == t, onClick = { onTheme(t) }, label = { Text(t.label) }) }
        }
        Text(
            "Signatures are stored encrypted on this phone only and are not included in backups.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
