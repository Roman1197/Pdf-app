package io.github.roman1197.pdfapp.core.pdf

enum class AppPlatform { Android, Ios }

enum class SaveAction {
    /** The system "create document" picker, pre-filled with [SavePolicy.suggestedName]. */
    SaveAsPicker,

    /** Replace the original through [SafeSave.overwrite]. Only on an explicit choice. */
    Overwrite,
}

enum class EditKind(val suffix: String) { Signed("signed"), Filled("filled"), Edited("edited") }

object SavePolicy {
    /**
     * What the Save button does by default.
     *
     * Android: a file opened through SAF or Share is a single-document URI, so the app has no
     * right to create a file "next to" it. The Save as picker (ACTION_CREATE_DOCUMENT) is therefore
     * the normal save path, opened in the original's folder where the provider allows it.
     * iOS: the same holds for files opened from other apps, so the export picker is the default.
     * Overwrite is always a separate, explicit menu item.
     */
    fun defaultAction(platform: AppPlatform): SaveAction = when (platform) {
        AppPlatform.Android -> SaveAction.SaveAsPicker
        AppPlatform.Ios -> SaveAction.SaveAsPicker
    }

    /** "contract.pdf" → "contract (signed).pdf"; does not stack suffixes ("x (signed) (signed)"). */
    fun suggestedName(originalName: String, kind: EditKind): String {
        val base = originalName.removeSuffix(".pdf").removeSuffix(".PDF").trim()
        val stripped = EditKind.entries.fold(base) { acc, k -> acc.removeSuffix(" (${k.suffix})") }
        val name = stripped.ifBlank { "document" }
        return "$name (${kind.suffix}).pdf"
    }
}
