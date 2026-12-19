package io.github.roman1197.pdfapp.core.pdf

/**
 * A file the person owns, outside the app: an Android SAF `content://` URI or an iOS file URL.
 */
data class Destination(val uri: String, val displayName: String)

/**
 * File operations the platform provides (SAF + filesDir on Android, FileManager on iOS).
 * Paths are inside the app's private storage; [Destination]s are outside it.
 */
interface FileGateway {
    /** Writes the private file's bytes to [to], truncating it. On Android SAF this is NOT atomic. */
    suspend fun writeTo(to: Destination, fromPrivate: String)
    suspend fun readFrom(from: Destination, toPrivate: String)
    suspend fun sha256(of: Destination): String
    suspend fun sha256Private(path: String): String
    suspend fun deletePrivate(path: String)
}

/** A backup that has not been cleaned up yet: a save was interrupted (crash, killed app, failed restore). */
data class PendingRecovery(
    val original: Destination,
    val backupPath: String,
    val backupSha256: String,
    val startedAtMillis: Long,
)

/** Survives process death, so a backup left by a crash is offered back on the next start. */
interface RecoveryJournal {
    suspend fun add(entry: PendingRecovery)
    suspend fun remove(backupPath: String)
    suspend fun pending(): List<PendingRecovery>
}

sealed interface SaveResult {
    data class Saved(val destination: Destination) : SaveResult

    /** Nothing was written: the new PDF did not validate, or the backup could not be made. */
    data class NotSaved(val reason: String) : SaveResult

    /** The write failed and the original was put back exactly as it was. */
    data class OriginalRestored(val reason: String) : SaveResult

    /**
     * The write failed and putting the original back failed too. The untouched original is kept at
     * [backupPath] and listed in the journal until the person restores or exports it.
     */
    data class BackupKept(val reason: String, val backupPath: String) : SaveResult
}

/**
 * Saves an edited PDF without ever risking the person's original.
 *
 * Overwriting through Android's Storage Access Framework opens the document in "wt" mode, which
 * truncates it first; a crash or a full disk mid-write leaves a broken file and there is no atomic
 * rename. So Overwrite here:
 *  1. validates the new PDF (still in private storage);
 *  2. copies the original into private storage and checks the copy byte for byte (SHA-256);
 *  3. records the backup in a journal that survives a crash;
 *  4. writes the new PDF over the original and reads it back to check it;
 *  5. deletes the backup only after that check passes. On any failure it writes the backup back.
 */
class SafeSave(
    private val files: FileGateway,
    private val journal: RecoveryJournal,
    private val backupDir: String,
    private val clock: () -> Long,
    private val newId: () -> String,
    /** Opens the file with the PDF engine; true if it is a readable PDF with the expected pages. */
    private val validate: suspend (privatePath: String) -> Boolean,
) {
    /** "Save as": the destination is a new, empty document the person just created in the picker. */
    suspend fun saveAs(resultPath: String, destination: Destination): SaveResult {
        if (!validate(resultPath)) return SaveResult.NotSaved("The edited PDF did not pass validation")
        val expected = files.sha256Private(resultPath)
        return try {
            files.writeTo(destination, resultPath)
            if (files.sha256(destination) == expected) SaveResult.Saved(destination)
            else SaveResult.NotSaved("The saved file did not match after writing")
        } catch (e: Exception) {
            SaveResult.NotSaved("Could not write: ${e.message}")
        }
    }

    suspend fun overwrite(resultPath: String, original: Destination): SaveResult {
        if (!validate(resultPath)) return SaveResult.NotSaved("The edited PDF did not pass validation")
        val expected = files.sha256Private(resultPath)

        // 1. Back up the original and prove the backup is identical.
        val backupPath = "$backupDir/${newId()}.pdf"
        val backupSha = try {
            files.readFrom(original, backupPath)
            val originalSha = files.sha256(original)
            val copySha = files.sha256Private(backupPath)
            if (originalSha != copySha) {
                files.deletePrivate(backupPath)
                return SaveResult.NotSaved("Could not make a reliable backup of the original")
            }
            copySha
        } catch (e: Exception) {
            runCatching { files.deletePrivate(backupPath) }
            return SaveResult.NotSaved("Could not back up the original: ${e.message}")
        }
        journal.add(PendingRecovery(original, backupPath, backupSha, clock()))

        // 2. Write over the original and verify what landed there.
        val failure: String? = try {
            files.writeTo(original, resultPath)
            if (files.sha256(original) == expected) null else "The file did not match after writing"
        } catch (e: Exception) {
            "Could not write: ${e.message}"
        }
        if (failure == null) {
            // The new file is in place and verified; a failed cleanup must not undo that.
            runCatching { files.deletePrivate(backupPath) }
            runCatching { journal.remove(backupPath) }
            return SaveResult.Saved(original)
        }

        // 3. Put the original back.
        return restore(PendingRecovery(original, backupPath, backupSha, 0), failure)
    }

    /** Restores an interrupted save found in the journal (call on app start, after asking). */
    suspend fun restore(entry: PendingRecovery, reason: String = "Interrupted save"): SaveResult {
        val restored = try {
            files.writeTo(entry.original, entry.backupPath)
            files.sha256(entry.original) == entry.backupSha256
        } catch (e: Exception) {
            false
        }
        return if (restored) {
            files.deletePrivate(entry.backupPath)
            journal.remove(entry.backupPath)
            SaveResult.OriginalRestored(reason)
        } else {
            SaveResult.BackupKept(reason, entry.backupPath)
        }
    }
}
