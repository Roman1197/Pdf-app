package io.github.roman1197.pdfapp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.roman1197.pdfapp.core.files.PickedFile
import io.github.roman1197.pdfapp.core.model.EditOp
import io.github.roman1197.pdfapp.core.model.EditSession
import io.github.roman1197.pdfapp.core.pdf.PasswordRequiredException
import io.github.roman1197.pdfapp.platform.OpenedDocument
import io.github.roman1197.pdfapp.platform.PlatformServices
import io.github.roman1197.pdfapp.ui.signatures.SignatureLibraryScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** One open document and its edits; [version] changes on every edit so the UI recomposes. */
class EditorState(val document: OpenedDocument) {
    val session = EditSession(document.pages)
    var version by mutableIntStateOf(0)
        private set

    fun perform(op: EditOp) { session.perform(op); version++ }
    fun undo() { session.undo(); version++ }
    fun redo() { session.redo(); version++ }
}

private class PasswordPrompt(val file: PickedFile, val wrong: Boolean)

@Composable
fun App(
    services: PlatformServices,
    /** Platform back handling: Android passes androidx.activity's BackHandler; iOS needs none. */
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit = { _, _ -> },
) {
    var theme by remember {
        mutableStateOf(AppTheme.entries.firstOrNull { it.name == services.setting(SETTING_THEME) } ?: AppTheme.CleanPaper)
    }
    PdfAppTheme(theme) {
        Surface(modifier = Modifier.fillMaxSize()) {
            var editor by remember { mutableStateOf<EditorState?>(null) }
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            var passwordPrompt by remember { mutableStateOf<PasswordPrompt?>(null) }
            val scope = rememberCoroutineScope()

            fun open(file: PickedFile, password: String? = null) {
                scope.launch {
                    busy = true
                    try {
                        val doc = services.open(file, password)
                        editor?.document?.close()
                        editor = EditorState(doc)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: PasswordRequiredException) {
                        passwordPrompt = PasswordPrompt(file, e.wrongPassword)
                    } catch (e: Exception) {
                        error = "Couldn't open ${file.displayName}: ${e.message ?: e::class.simpleName}"
                    } finally {
                        busy = false
                    }
                }
            }

            val incoming by services.incoming.collectAsState()
            LaunchedEffect(incoming) {
                incoming?.let {
                    services.consumeIncoming()
                    open(it)
                }
            }

            var showSignatures by remember { mutableStateOf(false) }
            var showPhotos by remember { mutableStateOf(false) }
            var showSettings by remember { mutableStateOf(false) }
            var askClose by remember { mutableStateOf(false) }
            val current = editor

            // Back goes one screen up at a time. On the home screen it asks before closing the app.
            backHandler(current != null) {
                current?.document?.close()
                editor = null
            }
            backHandler(current == null && (showSettings || showSignatures || showPhotos)) {
                showSettings = false
                showSignatures = false
                showPhotos = false
            }
            backHandler(current == null && !showSettings && !showSignatures && !showPhotos && passwordPrompt == null && !askClose) {
                askClose = true
            }

            if (current == null && showSettings) {
                SettingsScreen(
                    services = services,
                    theme = theme,
                    onTheme = {
                        theme = it
                        services.setSetting(SETTING_THEME, it.name)
                    },
                    onClose = { showSettings = false },
                )
            } else if (current == null && showSignatures) {
                SignatureLibraryScreen(services = services, onClose = { showSignatures = false })
            } else if (current == null && showPhotos) {
                PhotosToPdfScreen(
                    services = services,
                    onClose = { showPhotos = false },
                    onCreated = {
                        showPhotos = false
                        open(it)
                    },
                )
            } else if (current == null) {
                HomeScreen(
                    services = services,
                    busy = busy,
                    onOpen = { open(it) },
                    onSignatures = { showSignatures = true },
                    onPhotos = { showPhotos = true },
                    onSettings = { showSettings = true },
                    onScan = {
                        scope.launch {
                            try {
                                services.scanDocument()?.let { open(it) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = "The scanner isn't available: ${e.message ?: e::class.simpleName}"
                            }
                        }
                    },
                )
            } else {
                EditorScreen(
                    services = services,
                    state = current,
                    onClose = {
                        current.document.close()
                        editor = null
                    },
                )
            }

            passwordPrompt?.let { prompt ->
                PasswordDialog(
                    fileName = prompt.file.displayName,
                    wrong = prompt.wrong,
                    onDismiss = { passwordPrompt = null },
                    onSubmit = { pw ->
                        passwordPrompt = null
                        open(prompt.file, pw)
                    },
                )
            }

            AppLock(services)

            if (askClose) {
                AlertDialog(
                    onDismissRequest = { askClose = false },
                    title = { Text("Close the app?") },
                    confirmButton = { TextButton(onClick = { askClose = false; services.exitApp() }) { Text("Close") } },
                    dismissButton = { TextButton(onClick = { askClose = false }) { Text("Stay") } },
                )
            }

            error?.let { message ->
                AlertDialog(
                    onDismissRequest = { error = null },
                    confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
                    text = { Text(message) },
                )
            }
        }
    }
}

@Composable
private fun PasswordDialog(fileName: String, wrong: Boolean, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Password") },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(if (wrong) "Wrong password, try again" else "$fileName is protected") },
                isError = wrong,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
        },
        confirmButton = { TextButton(onClick = { onSubmit(password) }, enabled = password.isNotEmpty()) { Text("Open") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Covers the app until the person unlocks, when App lock is on; locks again after a minute away. */
@Composable
private fun AppLock(services: PlatformServices) {
    fun enabled() = services.setting(SETTING_LOCK) == "on" && services.canAuthenticate
    var locked by remember { mutableStateOf(enabled()) }
    var stoppedAt by remember { mutableStateOf<kotlin.time.TimeMark?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stoppedAt = kotlin.time.TimeSource.Monotonic.markNow() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        val away = stoppedAt?.elapsedNow()
        if (away != null && away.inWholeSeconds >= 60 && enabled()) locked = true
        stoppedAt = null
    }
    val scope = rememberCoroutineScope()
    if (!locked) return
    LaunchedEffect(Unit) { if (services.authenticate("Unlock PDF App")) locked = false }
    Surface(Modifier.fillMaxSize()) {
        androidx.compose.foundation.layout.Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
            androidx.compose.material3.Button(onClick = {
                scope.launch { if (services.authenticate("Unlock PDF App")) locked = false }
            }) { Text("Unlock") }
        }
    }
}
