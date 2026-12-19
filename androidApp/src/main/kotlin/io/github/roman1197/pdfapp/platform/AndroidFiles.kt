package io.github.roman1197.pdfapp.platform

import android.content.Context
import android.net.Uri
import io.github.roman1197.pdfapp.core.pdf.Destination
import io.github.roman1197.pdfapp.core.pdf.FileGateway
import io.github.roman1197.pdfapp.core.pdf.PendingRecovery
import io.github.roman1197.pdfapp.core.pdf.RecoveryJournal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Private paths are absolute, or relative to filesDir. Destinations are SAF content:// URIs. */
class AndroidFileGateway(private val context: Context) : FileGateway {
    private val resolver get() = context.contentResolver

    fun privateFile(path: String): File = if (path.startsWith("/")) File(path) else File(context.filesDir, path)

    override suspend fun writeTo(to: Destination, fromPrivate: String) = withContext(Dispatchers.IO) {
        // "wt" truncates first: this is the non-atomic step SafeSave protects against.
        val out = resolver.openOutputStream(Uri.parse(to.uri), "wt") ?: error("Can't write to ${to.displayName}")
        out.use { o -> privateFile(fromPrivate).inputStream().use { it.copyTo(o) }; o.flush() }
        Unit
    }

    override suspend fun readFrom(from: Destination, toPrivate: String) = withContext(Dispatchers.IO) {
        val target = privateFile(toPrivate).apply { parentFile?.mkdirs() }
        val input = resolver.openInputStream(Uri.parse(from.uri)) ?: error("Can't read ${from.displayName}")
        input.use { i -> target.outputStream().use { i.copyTo(it) } }
        Unit
    }

    override suspend fun sha256(of: Destination): String = withContext(Dispatchers.IO) {
        (resolver.openInputStream(Uri.parse(of.uri)) ?: error("Can't read ${of.displayName}")).use(::digest)
    }

    override suspend fun sha256Private(path: String): String = withContext(Dispatchers.IO) {
        privateFile(path).inputStream().use(::digest)
    }

    override suspend fun deletePrivate(path: String) = withContext(Dispatchers.IO) {
        privateFile(path).delete()
        Unit
    }

    private fun digest(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

/** The save journal, a small JSON file next to the backups (both excluded from device backups). */
class AndroidRecoveryJournal(context: Context) : RecoveryJournal {
    private val file = File(context.filesDir, "save-backups/journal.json")

    @Synchronized
    private fun read(): MutableList<PendingRecovery> {
        if (!file.isFile) return mutableListOf()
        val arr = runCatching { JSONArray(file.readText()) }.getOrElse { return mutableListOf() }
        return MutableList(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            PendingRecovery(
                original = Destination(o.getString("uri"), o.getString("name")),
                backupPath = o.getString("backup"),
                backupSha256 = o.getString("sha"),
                startedAtMillis = o.getLong("at"),
            )
        }
    }

    @Synchronized
    private fun write(entries: List<PendingRecovery>) {
        file.parentFile?.mkdirs()
        val arr = JSONArray()
        entries.forEach {
            arr.put(
                JSONObject().put("uri", it.original.uri).put("name", it.original.displayName)
                    .put("backup", it.backupPath).put("sha", it.backupSha256).put("at", it.startedAtMillis),
            )
        }
        val tmp = File(file.parentFile, "journal.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file) // atomic within private storage
    }

    override suspend fun add(entry: PendingRecovery) = withContext(Dispatchers.IO) { write(read() + entry) }
    override suspend fun remove(backupPath: String) =
        withContext(Dispatchers.IO) { write(read().filterNot { it.backupPath == backupPath }) }
    override suspend fun pending(): List<PendingRecovery> = withContext(Dispatchers.IO) { read() }
}
