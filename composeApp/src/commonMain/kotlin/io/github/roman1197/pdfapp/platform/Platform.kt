package io.github.roman1197.pdfapp.platform

import androidx.compose.ui.graphics.ImageBitmap
import io.github.roman1197.pdfapp.core.data.RecentFile
import io.github.roman1197.pdfapp.core.files.PickedFile
import io.github.roman1197.pdfapp.core.model.DocumentPages
import io.github.roman1197.pdfapp.core.model.EditOp
import io.github.roman1197.pdfapp.core.model.FormField
import io.github.roman1197.pdfapp.core.model.PageId
import io.github.roman1197.pdfapp.core.pdf.AppPlatform
import io.github.roman1197.pdfapp.core.pdf.Destination
import io.github.roman1197.pdfapp.core.pdf.PageOptions
import io.github.roman1197.pdfapp.core.pdf.PendingRecovery
import io.github.roman1197.pdfapp.core.pdf.SaveResult
import io.github.roman1197.pdfapp.core.signatures.SignatureVault
import kotlinx.coroutines.flow.StateFlow

/**
 * Everything the shared UI needs from the phone. Android implements it in :androidApp,
 * iOS in composeApp/iosMain.
 */
interface PlatformServices {
    val platform: AppPlatform

    /** Documents handed to the app from outside (Open with, Share). The UI consumes and clears them. */
    val incoming: StateFlow<PickedFile?>
    fun consumeIncoming()

    suspend fun pickPdf(): PickedFile?

    /**
     * Copies the file into private storage and opens it.
     * @throws io.github.roman1197.pdfapp.core.pdf.PasswordRequiredException when it needs a password.
     */
    suspend fun open(file: PickedFile, password: String? = null): OpenedDocument

    suspend fun recentFiles(): List<RecentFile>
    suspend fun forgetRecent(uri: String)

    /** System "create document" picker; null if the person cancelled. */
    suspend fun createDocument(suggestedName: String): Destination?

    /** Writes the edited PDF to a new file the person picked. */
    suspend fun saveAs(
        document: OpenedDocument,
        ops: List<EditOp>,
        flattenForms: Boolean,
        to: Destination,
        compressImages: Boolean = false,
    ): SaveResult

    /** Replaces the original, keeping a verified backup until the write is checked. */
    suspend fun overwrite(document: OpenedDocument, ops: List<EditOp>, flattenForms: Boolean): SaveResult

    suspend fun pendingRecoveries(): List<PendingRecovery>
    suspend fun restore(entry: PendingRecovery): SaveResult
    suspend fun discardRecovery(entry: PendingRecovery)

    fun share(destination: Destination)

    /** Closes the app (Android: finishes the activity). */
    fun exitApp()

    /** Encrypted, device-only storage for signatures (excluded from backups). */
    val signatureVault: SignatureVault

    /** Lets the person pick a photo of a signature on paper; returns a transparent PNG of the ink, or null. */
    suspend fun importSignaturePhoto(): ByteArray?

    fun encodePng(image: ImageBitmap): ByteArray
    fun decodeImage(bytes: ByteArray): ImageBitmap

    /** Hides the screen from screenshots and the app switcher while signatures are shown. */
    fun setScreenSecure(secure: Boolean)

    /** Photo Picker, several at once; empty if cancelled. */
    suspend fun pickPhotos(): List<PickedFile>

    suspend fun thumbnail(photo: PickedFile, maxPx: Int): ImageBitmap?

    /**
     * Builds a PDF from [photos] (each downscaled to ~2000 px and stored as JPEG) and returns it,
     * ready to open in the Editor.
     */
    suspend fun photosToPdf(photos: List<PhotoPage>, options: PageOptions, name: String): PickedFile

    /** The system document scanner (edge detection, perspective fix); returns the scanned PDF or null. */
    suspend fun scanDocument(): PickedFile?

    /** Today's date as people write it here, for the Date stamp. */
    fun today(): String

    fun setting(key: String): String?
    fun setSetting(key: String, value: String?)

    /** True if the phone can ask for a fingerprint, face or screen lock. */
    val canAuthenticate: Boolean

    /** Asks for fingerprint, face or the screen lock; true when it succeeded. */
    suspend fun authenticate(reason: String): Boolean
}

/** One photo in "Photos to PDF", with extra clockwise quarter turns the person added. */
data class PhotoPage(val photo: PickedFile, val quarterTurns: Int = 0)

interface OpenedDocument {
    val file: PickedFile
    val pages: DocumentPages

    /** The page as the viewer shows it (CropBox and /Rotate applied), [widthPx] wide. */
    suspend fun render(page: PageId, widthPx: Int): ImageBitmap

    suspend fun formFields(): List<FormField>

    /** False when the original was opened from Share/Open with and can't be written back. */
    val canOverwrite: Boolean

    fun close()
}
