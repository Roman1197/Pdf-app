package io.github.roman1197.pdfapp.core.pdf

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** In-memory files with failure injection, standing in for SAF. */
private class FakeFiles : FileGateway {
    val external = mutableMapOf<String, String>()
    val private = mutableMapOf<String, String>()

    /** Simulates SAF "wt": the target is truncated, part of the data is written, then it throws. */
    var failWriteToOriginalAfterTruncate = false
    var failRestore = false
    var corruptWrite = false
    var writes = 0

    override suspend fun writeTo(to: Destination, fromPrivate: String) {
        writes++
        val data = private.getValue(fromPrivate)
        val isRestore = fromPrivate.startsWith("backups/")
        if ((failWriteToOriginalAfterTruncate && !isRestore) || (failRestore && isRestore)) {
            external[to.uri] = data.take(data.length / 2)
            throw IllegalStateException("disk full")
        }
        external[to.uri] = if (corruptWrite && !isRestore) data.dropLast(1) else data
    }

    override suspend fun readFrom(from: Destination, toPrivate: String) {
        private[toPrivate] = external.getValue(from.uri)
    }

    override suspend fun sha256(of: Destination) = "h(" + external.getValue(of.uri) + ")"
    override suspend fun sha256Private(path: String) = "h(" + private.getValue(path) + ")"
    override suspend fun deletePrivate(path: String) { private.remove(path) }
}

private class FakeJournal : RecoveryJournal {
    val entries = mutableListOf<PendingRecovery>()
    override suspend fun add(entry: PendingRecovery) { entries += entry }
    override suspend fun remove(backupPath: String) { entries.removeAll { it.backupPath == backupPath } }
    override suspend fun pending() = entries.toList()
}

class SafeSaveTest {
    private val original = Destination("content://docs/contract.pdf", "contract.pdf")
    private val files = FakeFiles().apply {
        external[original.uri] = "%PDF original"
        private["work/out.pdf"] = "%PDF edited"
    }
    private val journal = FakeJournal()
    private var valid = true
    private val save = SafeSave(files, journal, "backups", clock = { 42L }, newId = { "b1" }, validate = { valid })

    @Test
    fun overwriteReplacesAndCleansUp() = runTest {
        val r = save.overwrite("work/out.pdf", original)
        assertEquals(SaveResult.Saved(original), r)
        assertEquals("%PDF edited", files.external[original.uri])
        assertTrue(files.private.keys.none { it.startsWith("backups/") }, "backup deleted after verification")
        assertTrue(journal.entries.isEmpty())
    }

    @Test
    fun failedWriteRestoresOriginal() = runTest {
        files.failWriteToOriginalAfterTruncate = true
        val r = save.overwrite("work/out.pdf", original)
        assertIs<SaveResult.OriginalRestored>(r)
        assertEquals("%PDF original", files.external[original.uri])
        assertTrue(journal.entries.isEmpty())
    }

    @Test
    fun corruptWriteIsCaughtByReadBackAndRestored() = runTest {
        files.corruptWrite = true
        assertIs<SaveResult.OriginalRestored>(save.overwrite("work/out.pdf", original))
        assertEquals("%PDF original", files.external[original.uri])
    }

    @Test
    fun backupIsKeptWhenRestoreAlsoFails() = runTest {
        files.failWriteToOriginalAfterTruncate = true
        files.failRestore = true
        val r = save.overwrite("work/out.pdf", original)
        assertIs<SaveResult.BackupKept>(r)
        assertEquals("%PDF original", files.private[r.backupPath], "untouched original kept privately")
        assertEquals(listOf(r.backupPath), journal.entries.map { it.backupPath }, "offered again on next start")

        // Next start: the disk has space again; restoring from the journal works.
        files.failRestore = false
        val again = save.restore(journal.pending().single())
        assertIs<SaveResult.OriginalRestored>(again)
        assertEquals("%PDF original", files.external[original.uri])
        assertTrue(journal.entries.isEmpty())
    }

    @Test
    fun invalidResultNeverTouchesOriginal() = runTest {
        valid = false
        assertIs<SaveResult.NotSaved>(save.overwrite("work/out.pdf", original))
        assertEquals(0, files.writes)
        assertEquals("%PDF original", files.external[original.uri])
    }

    @Test
    fun saveAsWritesAndVerifies() = runTest {
        val dest = Destination("content://docs/contract (signed).pdf", "contract (signed).pdf")
        files.external[dest.uri] = ""
        assertEquals(SaveResult.Saved(dest), save.saveAs("work/out.pdf", dest))
        assertEquals("%PDF original", files.external[original.uri])
        assertEquals("%PDF edited", files.external[dest.uri])
    }
}

class SavePolicyTest {
    @Test
    fun androidDefaultsToSaveAsPicker() {
        assertEquals(SaveAction.SaveAsPicker, SavePolicy.defaultAction(AppPlatform.Android))
    }

    @Test
    fun suggestedNames() {
        assertEquals("contract (signed).pdf", SavePolicy.suggestedName("contract.pdf", EditKind.Signed))
        assertEquals("contract (signed).pdf", SavePolicy.suggestedName("contract (signed).pdf", EditKind.Signed))
        assertEquals("form (filled).pdf", SavePolicy.suggestedName("form (edited).PDF", EditKind.Filled))
        assertEquals("document (edited).pdf", SavePolicy.suggestedName(".pdf", EditKind.Edited))
    }
}
