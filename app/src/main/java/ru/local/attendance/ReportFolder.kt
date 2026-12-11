package ru.local.attendance

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.OutputStream
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class ReportFile(val uri: Uri, val name: String, val modifiedAt: Long)

internal class ReportFolder(context: Context, prefsName: String = "report_folder") {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    suspend fun rememberFolder(tree: Uri) = withContext(Dispatchers.IO) {
        val root = treeDocument(tree)
        val selected = document(root)
        if (selected == null || selected.mime != Document.MIME_TYPE_DIR) throw MessageError(R.string.folder_failed)
        val chosen = if (selected.file.name == folderName) root else {
            children(root).firstOrNull { it.file.name == folderName && it.mime == Document.MIME_TYPE_DIR }?.file?.uri
                ?: DocumentsContract.createDocument(resolver, root, Document.MIME_TYPE_DIR, folderName)
                ?: throw MessageError(R.string.folder_failed)
        }
        val previous = savedFolder()
        resolver.takePersistableUriPermission(tree, readWrite)
        prefs.edit().putString("uri", chosen.toString()).apply()
        val oldTree = previous?.let(::treeGrant)
        if (oldTree != null && oldTree != tree) {
            runCatching { resolver.releasePersistableUriPermission(oldTree, readWrite) }
        }
    }

    suspend fun list(): List<ReportFile> = withContext(Dispatchers.IO) {
        children(requireFolder()).asSequence()
            .filter { it.mime != Document.MIME_TYPE_DIR && it.file.name.endsWith(".docx", ignoreCase = true) }
            .map { it.file }
            .sortedWith(compareByDescending<ReportFile> { it.modifiedAt }.thenBy { it.name.lowercase(Locale.ROOT) })
            .toList()
    }

    suspend fun save(name: String, write: (OutputStream) -> Unit): String = withContext(Dispatchers.IO) {
        writes.withLock {
            val folder = requireFolder()
            val names = children(folder).mapTo(HashSet()) { it.file.name.lowercase(Locale.ROOT) }
            val filename = nextFilename(name, names)
            val uri = try {
                DocumentsContract.createDocument(resolver, folder, WordReport.MIME, filename)
            } catch (_: SecurityException) { throw MessageError(R.string.folder_required) }
                ?: throw MessageError(R.string.file_unavailable)
            try {
                val stream = resolver.openOutputStream(uri, "w") ?: throw MessageError(R.string.file_unavailable)
                stream.use(write)
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                if (e is SecurityException) throw MessageError(R.string.folder_required)
                throw e
            }
            runCatching { document(uri)?.file?.name }.getOrNull() ?: filename
        }
    }

    suspend fun canRead(file: ReportFile): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            document(file.uri) != null && resolver.openFileDescriptor(file.uri, "r")?.use { true } == true
        }.getOrDefault(false)
    }

    private fun savedFolder(): Uri? = prefs.getString("uri", null)?.let(Uri::parse)

    private fun requireFolder(): Uri {
        val folder = savedFolder() ?: throw MessageError(R.string.folder_required)
        try {
            val tree = treeGrant(folder)
            val granted = resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission }
            if (granted && document(folder)?.mime == Document.MIME_TYPE_DIR) return folder
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* A removed or inaccessible tree can be picked again. */ }
        throw MessageError(R.string.folder_required)
    }

    private fun treeGrant(uri: Uri): Uri =
        DocumentsContract.buildTreeDocumentUri(requireNotNull(uri.authority), DocumentsContract.getTreeDocumentId(uri))

    private fun treeDocument(tree: Uri): Uri =
        DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private data class Entry(val file: ReportFile, val mime: String?)

    private fun query(queryUri: Uri, tree: Uri): List<Entry>? {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_MIME_TYPE)
        return resolver.query(queryUri, columns, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
                    add(Entry(ReportFile(uri, cursor.getString(1).orEmpty(), cursor.getLong(2)), cursor.getString(3)))
                }
            }
        }
    }

    private fun document(uri: Uri) = query(uri, uri)?.firstOrNull()

    private fun children(folder: Uri): List<Entry> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getDocumentId(folder))
        return try {
            query(uri, folder) ?: throw MessageError(R.string.folder_required)
        } catch (_: SecurityException) { throw MessageError(R.string.folder_required) }
    }

    companion object {
        private const val folderName = "Посещаемость"
        private const val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        private val writes = Mutex()

        fun picker(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(readWrite or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                    DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents"))
            }
        }

        internal fun nextFilename(input: String, takenLowercase: Set<String>): String {
            val safeName = input.map { if (it in "\\/:*?\"<>|" || it.isISOControl()) '_' else it }.joinToString("")
            val stem = WordReport.filename(safeName)
                .dropLast(5).trim().trim('.').take(100).ifBlank { "Attendance" }
            var candidate = "$stem.docx"
            var suffix = 2
            while (candidate.lowercase(Locale.ROOT) in takenLowercase) {
                candidate = "$stem (${suffix++}).docx"
            }
            return candidate
        }
    }
}
