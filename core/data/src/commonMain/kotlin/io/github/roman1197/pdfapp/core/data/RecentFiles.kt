package io.github.roman1197.pdfapp.core.data

/** A file the person opened before. [uri] is a persisted SAF URI or an iOS security-scoped bookmark. */
data class RecentFile(val uri: String, val displayName: String, val pageCount: Int, val openedAtMillis: Long)

/** Recent files, newest first. Backed by SQLDelight or Room KMP from M1; in memory until then. */
interface RecentFiles {
    suspend fun list(): List<RecentFile>
    suspend fun touch(file: RecentFile)
    suspend fun remove(uri: String)
}

class InMemoryRecentFiles(private val limit: Int = 20) : RecentFiles {
    private val items = ArrayList<RecentFile>()

    override suspend fun list(): List<RecentFile> = items.sortedByDescending { it.openedAtMillis }

    override suspend fun touch(file: RecentFile) {
        items.removeAll { it.uri == file.uri }
        items += file
        if (items.size > limit) items.remove(items.minBy { it.openedAtMillis })
    }

    override suspend fun remove(uri: String) {
        items.removeAll { it.uri == uri }
    }
}
