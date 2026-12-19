package io.github.roman1197.pdfapp.core.files

/**
 * System pickers and the Share sheet, one interface for both platforms.
 * Android: Storage Access Framework (ACTION_OPEN_DOCUMENT / ACTION_CREATE_DOCUMENT) and the Photo Picker.
 * iOS: UIDocumentPickerViewController (open and export) and PHPickerViewController.
 * Implementations arrive in M1 (files) and M2 (photos, scanner).
 */
interface Pickers {
    /** Returns the picked document's URI, or null if the person cancelled. */
    suspend fun openPdf(): PickedFile?

    /**
     * "Save as": lets the person choose name and folder for a new file, pre-filled with [suggestedName].
     * This is the normal save path on Android (see SavePolicy). Returns null if cancelled.
     */
    suspend fun createDocument(suggestedName: String, mimeType: String = "application/pdf"): PickedFile?

    suspend fun pickImages(max: Int): List<PickedFile>

    suspend fun share(uri: String, mimeType: String = "application/pdf")
}

data class PickedFile(val uri: String, val displayName: String)
