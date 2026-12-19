package io.github.roman1197.pdfapp.platform

import io.github.roman1197.pdfapp.core.data.InMemoryRecentFiles
import io.github.roman1197.pdfapp.core.data.RecentFile
import io.github.roman1197.pdfapp.core.files.PickedFile
import io.github.roman1197.pdfapp.core.model.EditOp
import io.github.roman1197.pdfapp.core.pdf.AppPlatform
import io.github.roman1197.pdfapp.core.pdf.Destination
import io.github.roman1197.pdfapp.core.pdf.PageOptions
import io.github.roman1197.pdfapp.core.pdf.PendingRecovery
import io.github.roman1197.pdfapp.core.pdf.SaveResult
import io.github.roman1197.pdfapp.core.signatures.Signature
import io.github.roman1197.pdfapp.core.signatures.SignatureVault
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * iOS services. The Android app is built first; on iOS the file picker and PDFKit engine come later,
 * so for now opening a file reports that it isn't available yet.
 */
class IosPlatformServices : PlatformServices {
    override val platform = AppPlatform.Ios
    private val _incoming = MutableStateFlow<PickedFile?>(null)
    override val incoming: StateFlow<PickedFile?> = _incoming
    private val recents = InMemoryRecentFiles()

    override fun consumeIncoming() { _incoming.value = null }
    override suspend fun pickPdf(): PickedFile? = throw UnsupportedOperationException("Opening files on iPhone is coming soon")
    override suspend fun open(file: PickedFile, password: String?): OpenedDocument =
        throw UnsupportedOperationException("Opening files on iPhone is coming soon")
    override suspend fun recentFiles(): List<RecentFile> = recents.list()
    override suspend fun forgetRecent(uri: String) = recents.remove(uri)
    override suspend fun createDocument(suggestedName: String): Destination? = null
    override suspend fun saveAs(document: OpenedDocument, ops: List<EditOp>, flattenForms: Boolean, to: Destination, compressImages: Boolean) =
        SaveResult.NotSaved("Not available on iPhone yet")
    override suspend fun overwrite(document: OpenedDocument, ops: List<EditOp>, flattenForms: Boolean) =
        SaveResult.NotSaved("Not available on iPhone yet")
    override suspend fun pendingRecoveries(): List<PendingRecovery> = emptyList()
    override suspend fun restore(entry: PendingRecovery) = SaveResult.NotSaved("Not available on iPhone yet")
    override suspend fun discardRecovery(entry: PendingRecovery) = Unit
    override fun share(destination: Destination) = Unit
    override fun exitApp() = Unit // iOS apps are not closed programmatically

    override val signatureVault: SignatureVault = object : SignatureVault {
        private val items = mutableMapOf<String, Signature>()
        override suspend fun list() = items.values.toList()
        override suspend fun save(signature: Signature) { items[signature.id] = signature }
        override suspend fun load(id: String) = items[id]
        override suspend fun delete(id: String) { items.remove(id) }
    }
    override suspend fun importSignaturePhoto(): ByteArray? = null
    override fun encodePng(image: ImageBitmap): ByteArray = ByteArray(0)
    override fun decodeImage(bytes: ByteArray): ImageBitmap = ImageBitmap(1, 1)
    override fun setScreenSecure(secure: Boolean) = Unit
    override suspend fun pickPhotos(): List<PickedFile> = emptyList()
    override suspend fun thumbnail(photo: PickedFile, maxPx: Int): ImageBitmap? = null
    override suspend fun photosToPdf(photos: List<PhotoPage>, options: PageOptions, name: String): PickedFile =
        throw UnsupportedOperationException("Not available on iPhone yet")
    override suspend fun scanDocument(): PickedFile? = throw UnsupportedOperationException("Not available on iPhone yet")
    override fun today(): String = ""
    private val settings = mutableMapOf<String, String>()
    override fun setting(key: String): String? = settings[key]
    override fun setSetting(key: String, value: String?) { if (value == null) settings.remove(key) else settings[key] = value }
    override val canAuthenticate: Boolean = false
    override suspend fun authenticate(reason: String): Boolean = true
}
