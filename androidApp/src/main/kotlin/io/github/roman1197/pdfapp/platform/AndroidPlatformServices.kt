package io.github.roman1197.pdfapp.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.IntentSender
import androidx.activity.result.IntentSenderRequest
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import io.github.roman1197.pdfapp.core.pdf.PageOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.ui.graphics.asAndroidBitmap
import io.github.roman1197.pdfapp.core.signatures.SignatureVault
import java.io.ByteArrayOutputStream
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import io.github.roman1197.pdfapp.core.data.RecentFile
import io.github.roman1197.pdfapp.core.files.PickedFile
import io.github.roman1197.pdfapp.core.model.DocumentPages
import io.github.roman1197.pdfapp.core.model.EditOp
import io.github.roman1197.pdfapp.core.model.FormField
import io.github.roman1197.pdfapp.core.model.PageId
import io.github.roman1197.pdfapp.core.model.PageSource
import io.github.roman1197.pdfapp.core.pdf.AppPlatform
import io.github.roman1197.pdfapp.core.pdf.Destination
import io.github.roman1197.pdfapp.core.pdf.PasswordRequiredException
import io.github.roman1197.pdfapp.core.pdf.PendingRecovery
import io.github.roman1197.pdfapp.core.pdf.SafeSave
import io.github.roman1197.pdfapp.core.pdf.SaveResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Must be created in Activity.onCreate: it registers the system pickers. */
class AndroidPlatformServices(private val activity: FragmentActivity) : PlatformServices {
    private val context: Context = activity.applicationContext
    override val platform = AppPlatform.Android

    private val _incoming = MutableStateFlow<PickedFile?>(null)
    override val incoming: StateFlow<PickedFile?> = _incoming
    override fun consumeIncoming() { _incoming.value = null }

    private val files = AndroidFileGateway(context)
    private val journal = AndroidRecoveryJournal(context)
    private val workDir = File(context.cacheDir, "work").apply { mkdirs() }

    private var pendingOpen: CompletableDeferred<Uri?>? = null
    private val openLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        pendingOpen?.complete(it)
    }
    private var pendingCreate: CompletableDeferred<Uri?>? = null
    private val createLauncher = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        pendingCreate?.complete(it)
    }

    private var pendingImage: CompletableDeferred<Uri?>? = null
    private val imageLauncher = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        pendingImage?.complete(it)
    }

    override val signatureVault: SignatureVault = AndroidSignatureVault(context)

    override suspend fun importSignaturePhoto(): ByteArray? {
        val deferred = CompletableDeferred<Uri?>().also { pendingImage = it }
        imageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        val uri = deferred.await() ?: return null
        return withContext(Dispatchers.Default) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
            SignaturePhoto.extractInk(bytes)
        }
    }

    override fun encodePng(image: ImageBitmap): ByteArray =
        ByteArrayOutputStream().also { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    override fun decodeImage(bytes: ByteArray): ImageBitmap =
        (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)).asImageBitmap()

    private var pendingPhotos: CompletableDeferred<List<Uri>>? = null
    private val photosLauncher = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) {
        pendingPhotos?.complete(it)
    }

    override suspend fun pickPhotos(): List<PickedFile> {
        val deferred = CompletableDeferred<List<Uri>>().also { pendingPhotos = it }
        photosLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        return deferred.await().map { PickedFile(it.toString(), displayName(it)) }
    }

    override suspend fun thumbnail(photo: PickedFile, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        AndroidPhotos.decode(context, Uri.parse(photo.uri), maxPx)?.asImageBitmap()
    }

    override suspend fun photosToPdf(photos: List<PhotoPage>, options: PageOptions, name: String): PickedFile =
        withContext(Dispatchers.IO) {
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.US).format(java.util.Date())
            val fileName = "$name $stamp.pdf"
            val out = File(File(context.cacheDir, "created"), fileName)
            AndroidPhotos.toPdf(context, photos, options, out)
            PickedFile(Uri.fromFile(out).toString(), fileName)
        }

    private var pendingScan: CompletableDeferred<Uri?>? = null
    private val scanLauncher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val uri = if (result.resultCode == Activity.RESULT_OK) {
            GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pdf?.uri
        } else null
        pendingScan?.complete(uri)
    }

    override suspend fun scanDocument(): PickedFile? {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        val sender = CompletableDeferred<IntentSender>()
        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
            .addOnSuccessListener { sender.complete(it) }
            .addOnFailureListener { sender.completeExceptionally(it) }
        val deferred = CompletableDeferred<Uri?>().also { pendingScan = it }
        scanLauncher.launch(IntentSenderRequest.Builder(sender.await()).build())
        val uri = deferred.await() ?: return null
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.US).format(java.util.Date())
        return PickedFile(uri.toString(), "Scan $stamp.pdf")
    }

    private val settingsPrefs by lazy { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    override fun setting(key: String): String? = settingsPrefs.getString(key, null)
    override fun setSetting(key: String, value: String?) {
        settingsPrefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }

    override val canAuthenticate: Boolean
        get() = BiometricManager.from(activity).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) ==
            BiometricManager.BIOMETRIC_SUCCESS

    override suspend fun authenticate(reason: String): Boolean {
        val result = CompletableDeferred<Boolean>()
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { result.complete(true) }
                override fun onAuthenticationError(code: Int, msg: CharSequence) { result.complete(false) }
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(reason)
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build(),
        )
        return result.await()
    }

    override fun today(): String =
        java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date())

    override fun setScreenSecure(secure: Boolean) {
        activity.runOnUiThread {
            if (secure) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    init {
        PDFBoxResourceLoader.init(context)
        // Working copies from an earlier run are never needed again.
        workDir.listFiles()?.forEach { it.delete() }
    }

    /** Called for ACTION_VIEW / ACTION_SEND intents. */
    fun handleIntent(intent: Intent?) {
        val uri: Uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> @Suppress("DEPRECATION") intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            else -> null
        } ?: return
        _incoming.value = PickedFile(uri.toString(), displayName(uri))
    }

    override suspend fun pickPdf(): PickedFile? {
        val deferred = CompletableDeferred<Uri?>().also { pendingOpen = it }
        openLauncher.launch(arrayOf("application/pdf"))
        val uri = deferred.await() ?: return null
        // Keep access across restarts so Recent files keep working; ask for write too, for Overwrite.
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }.recoverCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return PickedFile(uri.toString(), displayName(uri))
    }

    override suspend fun open(file: PickedFile, password: String?): OpenedDocument = withContext(Dispatchers.IO) {
        val uri = Uri.parse(file.uri)
        val copy = File(workDir, "${UUID.randomUUID()}.pdf")
        val input = try {
            context.contentResolver.openInputStream(uri)
        } catch (e: SecurityException) {
            forgetRecentBlocking(file.uri)
            throw IllegalStateException("The app no longer has access to this file. Open it again from Files.")
        } ?: error("Can't read the file")
        input.use { i -> copy.outputStream().use { i.copyTo(it) } }

        // PdfBox reads the structure (page boxes, encryption); PdfRenderer draws.
        var working = copy
        val pages = try {
            PdfBoxWriter.load(copy, password).use { doc ->
                if (doc.isEncrypted) {
                    // PdfRenderer can't open encrypted files: keep a decrypted private working copy.
                    working = File(workDir, "${UUID.randomUUID()}-plain.pdf")
                    doc.isAllSecurityToBeRemoved = true
                    doc.save(working)
                    copy.delete()
                }
                DocumentPages.open(doc.pages.map(PdfBoxWriter::pageBox))
            }
        } catch (e: InvalidPasswordException) {
            copy.delete()
            throw PasswordRequiredException(wrongPassword = password != null)
        }

        touchRecent(RecentFile(file.uri, file.displayName, pages.size, System.currentTimeMillis()))
        AndroidDocument(context, file, working, pages, canOverwrite = hasWriteAccess(uri))
    }

    private fun hasWriteAccess(uri: Uri) =
        context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }

    override suspend fun createDocument(suggestedName: String): Destination? {
        val deferred = CompletableDeferred<Uri?>().also { pendingCreate = it }
        createLauncher.launch(suggestedName)
        val uri = deferred.await() ?: return null
        return Destination(uri.toString(), displayName(uri))
    }

    private fun safeSave() = SafeSave(
        files = files,
        journal = journal,
        backupDir = "save-backups",
        clock = System::currentTimeMillis,
        newId = { UUID.randomUUID().toString() },
        validate = { path ->
            runCatching { PdfBoxWriter.load(files.privateFile(path), null).use { it.numberOfPages > 0 } }.getOrDefault(false)
        },
    )

    private suspend fun writeResult(document: OpenedDocument, ops: List<EditOp>, flattenForms: Boolean, compress: Boolean = false): File =
        withContext(Dispatchers.IO) {
            val doc = document as AndroidDocument
            val out = File(workDir, "${UUID.randomUUID()}-out.pdf")
            PdfBoxWriter.save(context, doc.workFile, null, doc.pages, ops, out, flattenForms, compress)
            out
        }

    override suspend fun saveAs(
        document: OpenedDocument,
        ops: List<EditOp>,
        flattenForms: Boolean,
        to: Destination,
        compressImages: Boolean,
    ): SaveResult {
        val out = writeResult(document, ops, flattenForms, compressImages)
        return try { safeSave().saveAs(out.absolutePath, to) } finally { out.delete() }
    }

    override suspend fun overwrite(document: OpenedDocument, ops: List<EditOp>, flattenForms: Boolean): SaveResult {
        val out = writeResult(document, ops, flattenForms)
        val original = Destination(document.file.uri, document.file.displayName)
        return try { safeSave().overwrite(out.absolutePath, original) } finally { out.delete() }
    }

    override suspend fun pendingRecoveries(): List<PendingRecovery> = journal.pending()
    override suspend fun restore(entry: PendingRecovery): SaveResult = safeSave().restore(entry)
    override suspend fun discardRecovery(entry: PendingRecovery) {
        files.deletePrivate(entry.backupPath)
        journal.remove(entry.backupPath)
    }

    override fun exitApp() {
        activity.finish()
    }

    override fun share(destination: Destination) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, Uri.parse(destination.uri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            activity.startActivity(Intent.createChooser(send, destination.displayName))
        } catch (_: ActivityNotFoundException) {
        }
    }

    // Recent files: a small JSON list in SharedPreferences.
    private val prefs = context.getSharedPreferences("recent_files", Context.MODE_PRIVATE)

    private fun readRecents(): List<RecentFile> {
        val arr = runCatching { JSONArray(prefs.getString("items", "[]")) }.getOrElse { JSONArray() }
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            RecentFile(o.getString("uri"), o.getString("name"), o.getInt("pages"), o.getLong("at"))
        }
    }

    private fun writeRecents(items: List<RecentFile>) {
        val arr = JSONArray()
        items.sortedByDescending { it.openedAtMillis }.take(20).forEach {
            arr.put(JSONObject().put("uri", it.uri).put("name", it.displayName).put("pages", it.pageCount).put("at", it.openedAtMillis))
        }
        prefs.edit().putString("items", arr.toString()).apply()
    }

    private fun touchRecent(file: RecentFile) {
        // Only files the app can reopen later (persisted permission) belong in Recent.
        val uri = Uri.parse(file.uri)
        if (context.contentResolver.persistedUriPermissions.none { it.uri == uri }) return
        writeRecents(readRecents().filterNot { it.uri == file.uri } + file)
    }

    private fun forgetRecentBlocking(uri: String) = writeRecents(readRecents().filterNot { it.uri == uri })

    override suspend fun recentFiles(): List<RecentFile> = withContext(Dispatchers.IO) { readRecents() }
    override suspend fun forgetRecent(uri: String) = withContext(Dispatchers.IO) {
        forgetRecentBlocking(uri)
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        Unit
    }

    private fun displayName(uri: Uri): String {
        val fromProvider = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: "document.pdf"
    }
}

/** An open document: a private working copy rendered with the system PdfRenderer. */
class AndroidDocument(
    private val context: Context,
    override val file: PickedFile,
    val workFile: File,
    override val pages: DocumentPages,
    override val canOverwrite: Boolean,
) : OpenedDocument {
    private val pfd = ParcelFileDescriptor.open(workFile, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    private val lock = Mutex() // PdfRenderer allows one open page at a time

    override suspend fun render(page: PageId, widthPx: Int): ImageBitmap = lock.withLock {
        withContext(Dispatchers.IO) {
            val index = (pages[page].source as PageSource.Original).index
            renderer.openPage(index).use { p ->
                val height = (widthPx.toLong() * p.height / p.width).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(widthPx, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap.asImageBitmap()
            }
        }
    }

    override suspend fun formFields(): List<FormField> = withContext(Dispatchers.IO) {
        PdfBoxWriter.load(workFile, null).use { PdfBoxWriter.formFields(it, pages) }
    }

    override fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
        workFile.delete()
    }
}
