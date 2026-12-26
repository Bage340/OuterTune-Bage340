package com.dd3boh.outertune.playback.downloadManager

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.documentfile.provider.TreeDocumentFileOt
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.utils.scanners.LocalMediaScanner.Companion.scanDfRecursive
import com.dd3boh.outertune.utils.scanners.documentFileFromUri
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Only positive, fresh observations; an incomplete scan cannot establish absence. */
internal data class ExternalDownloadFolderScan(
    val verifiedFiles: Map<String, Uri>,
    val readableFolders: Int,
    val unavailableFolders: Int,
) {
    val complete: Boolean get() = unavailableFolders == 0
}

class DownloadDirectoryManagerOt(private var context: Context, private var dir: Uri, extraDirs: List<Uri>) {
    val TAG = DownloadDirectoryManagerOt::class.simpleName.toString()
    var mainDir: DocumentFile? = null
    var allDirs: List<DocumentFile> = mutableListOf()

    private val fileIndexLock = Any()
    private var configuredDirs: List<Uri> = emptyList()
    private var availableFiles: Set<DocumentFile> = emptySet()
    private var availableFilesById: Map<String, DocumentFile> = emptyMap()
    private val previewChannel = BuildConfig.FLAVOR.startsWith("preview")
    private var folderConfigurationGeneration = 0L
    private var partialFileIndex = false

    init {
        doInit(context, dir, extraDirs)
    }

    fun doInit(context: Context, dir: Uri, extraDirs: List<Uri>) {
        Log.i(TAG, "Initializing download manager (directory configured=${dir != Uri.EMPTY})")
        if (previewChannel) {
            initIndependentPreviewFolders(context, dir, extraDirs)
            return
        }
        this.context = context
        this.dir = dir
        configuredDirs = (listOf(dir) + extraDirs).filter { it != Uri.EMPTY }.distinct()
        try {
            mainDir = documentFileFromUri(context, dir)
            if (mainDir == null || !mainDir!!.isDirectory) {
                throw IOException("Invalid directory")
            }

            // TODO: .nomedia for downloads folder (permission denied)
//            if (!mainDir!!.listFiles().any { it.name == ".nomedia" }) {
//                documentFileFromUri(context, dir)?.createFile("audio/mka", ".nomedia")
//            }

            val newAllDirs = mutableListOf<DocumentFile>()
            newAllDirs.add(mainDir!!)
            if (extraDirs.isNotEmpty()) {
                newAllDirs.addAll(
                    documentFileFromUri(context, configuredDirs.filterNot { it == dir }).filter { it.isDirectory }
                )
            }
            allDirs = newAllDirs.toList()
            replaceFileIndex(emptyList())
            Log.i(TAG, "Download manager initialized successfully. ${allDirs.size}")
        } catch (e: Exception) {
            if (mainDir == null) {
                Log.w(TAG, "Failed to initiate download manager: No directory provided")
            } else if (!mainDir!!.isDirectory) {
                Log.w(TAG, "Failed to initiate download manager: Not a valid directory")
            } else {
                Log.e(TAG, "Failed to initiate download manager: " + e.message)
            }

            mainDir = null
            allDirs = mutableListOf()
            replaceFileIndex(emptyList())
//            reportException(e)
//            Toast.makeText(context, "Failed to initiate download manager: " + e.message, Toast.LENGTH_LONG).show()
            // TODO: snackbar for failed uri or not set up?
        }
    }

    private fun initIndependentPreviewFolders(context: Context, dir: Uri, extraDirs: List<Uri>) {
        val roots = (listOf(dir) + extraDirs).filter { it != Uri.EMPTY }.distinct()
        val resolved = roots.mapNotNull { root ->
            readablePreviewFolder(context, root)?.let { root to it }
        }
        synchronized(fileIndexLock) {
            val sameConfiguration = this.context === context && this.dir == dir && configuredDirs == roots
            folderConfigurationGeneration++
            this.context = context
            this.dir = dir
            configuredDirs = roots
            mainDir = resolved.firstOrNull { it.first == dir }?.second
            allDirs = resolved.map { it.second }
            if (!sameConfiguration) {
                availableFiles = emptySet()
                availableFilesById = emptyMap()
            }
            partialFileIndex = resolved.size != roots.size
        }
    }

    private fun readablePreviewFolder(context: Context, uri: Uri): DocumentFile? = try {
        documentFileFromUri(context, uri)?.takeIf { it.exists() && it.isDirectory && it.canRead() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private data class FolderConfiguration(
        val generation: Long,
        val context: Context,
        val primary: Uri,
        val roots: List<Uri>,
        val directFiles: List<DocumentFile>,
    )

    /** A deliberate Preview rescan. Do not use partial answers for delete/enqueue preflights. */
    internal fun refreshIndependentPreviewFolders(checkActive: () -> Unit): ExternalDownloadFolderScan? {
        check(previewChannel)
        val start = synchronized(fileIndexLock) {
            FolderConfiguration(folderConfigurationGeneration, context, dir, configuredDirs, allDirs)
        }
        val folders = if (start.roots.isEmpty()) start.directFiles.map { it.uri to it }
        else start.roots.map { it to null }
        val good = ArrayList<Pair<Uri, DocumentFile>>()
        val files = ArrayList<DocumentFile>()
        val verified = linkedMapOf<String, DocumentFile>()
        for ((key, direct) in folders) {
            checkActive()
            val directory = direct ?: readablePreviewFolder(start.context, key) ?: continue
            try {
                if (direct != null && (!directory.exists() || !directory.isDirectory || !directory.canRead())) continue
                val children = ArrayList<DocumentFile>()
                scanDfRecursive(directory, children, scanHidden = true, failFast = true, checkActive = checkActive)
                val fresh = arrayListOf<Pair<String, DocumentFile>>()
                for (file in children) {
                    checkActive()
                    val id = mediaIdFromDownloadFileName(file.name, previewChannel) ?: continue
                    if (isValidatedDownloadFile(file)) fresh += id to file
                }
                good += key to directory
                files += children
                fresh.forEach { (id, file) -> verified.putIfAbsent(id, file) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Discard just this folder's unfinished observation, not the other folders.
            }
        }
        checkActive()
        val unavailable = folders.size - good.size
        return synchronized(fileIndexLock) {
            if (start.generation != folderConfigurationGeneration) return@synchronized null
            if (start.roots.isNotEmpty()) {
                mainDir = good.firstOrNull { it.first == start.primary }?.second
                allDirs = good.map { it.second }
            }
            partialFileIndex = unavailable != 0
            availableFilesById = if (partialFileIndex) availableFilesById + verified else verified
            availableFiles = if (partialFileIndex) {
                (availableFiles.toList() + files).distinctBy { it.uri }.toSet()
            } else files.toSet()
            ExternalDownloadFolderScan(verified.mapValues { it.value.uri }, good.size, unavailable)
        }
    }

    fun deleteFile(mediaId: String): Boolean {
        val file = isExists(mediaId)
        val deleted = file?.delete() == true
        if (deleted) {
            synchronized(fileIndexLock) {
                availableFiles = availableFiles - file
                availableFilesById = availableFilesById - mediaId
            }
        }
        return deleted
    }

    fun saveFile(mediaId: String, input: InputStream, displayName: String?): Uri? {
        val directory = mainDir ?: throw IOException("Invalid directory")
        return savePendingFile(directory, mediaId, displayName) { output -> input.copyTo(output) }
    }

    private fun copyDirectory(expectedDirectory: Uri): DocumentFile =
        mainDir?.takeIf { it.uri == expectedDirectory && it.isDirectory && it.canRead() }
            ?: throw IOException("Copy destination is unavailable or changed")

    internal fun existingCopyTarget(expectedDirectory: Uri, mediaId: String): Uri? {
        val directory = copyDirectory(expectedDirectory)
        val files = if (directory is TreeDocumentFileOt) directory.listFilesOrThrow() else directory.listFiles()
        val matches = files.filter { mediaIdFromDownloadFileName(it.name, previewChannel) == mediaId }
        if (matches.size > 1) throw IOException("Ambiguous copy destination")
        return matches.singleOrNull()?.uri
    }

    internal fun openCopyReadback(uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw IOException("Copy readback is unavailable")

    internal fun saveVerifiedCopy(
        expectedDirectory: Uri,
        mediaId: String,
        displayName: String?,
        write: (OutputStream) -> Unit,
        verify: (Uri) -> Unit,
    ): Uri {
        fun requireAbsent() {
            if (existingCopyTarget(expectedDirectory, mediaId) != null) {
                throw IOException("Copy destination already contains this download")
            }
        }
        requireAbsent()
        return savePendingFile(
            copyDirectory(expectedDirectory), mediaId, displayName,
            verify = { uri ->
                copyDirectory(expectedDirectory)
                verify(uri)
            },
            beforePublish = ::requireAbsent,
            write = write,
        ) ?: throw IOException("Could not create a pending copy")
    }

    private fun savePendingFile(
        directory: DocumentFile,
        mediaId: String,
        displayName: String?,
        verify: ((Uri) -> Unit)? = null,
        beforePublish: (() -> Unit)? = null,
        write: (OutputStream) -> Unit,
    ): Uri? {
        if (!directory.isDirectory) throw IOException("Invalid directory")
        val resolver = context.contentResolver
        val fileName = buildDownloadFileName(displayName, mediaId, previewChannel)
        // Never publish the final name until the temporary copy has completed and, when requested,
        // the provider has returned the exact bytes from that copy.
        val pendingFile = directory.createFile("application/octet-stream", "pending-${UUID.randomUUID()}.partial")
            ?: return null
        try {
            val output = resolver.openOutputStream(pendingFile.uri)
                ?: throw IOException("Unable to open pending download file")
            output.use(write)
            verify?.invoke(pendingFile.uri)
            beforePublish?.invoke()
            if (!pendingFile.renameTo(fileName) || mediaIdFromDownloadFileName(pendingFile.name, previewChannel) != mediaId) {
                throw IOException("Unable to publish completed download file")
            }
            verify?.invoke(pendingFile.uri)
            addToFileIndex(mediaId, pendingFile)
            return pendingFile.uri
        } catch (error: Exception) {
            // Only this operation's newly created document may be discarded.
            try {
                pendingFile.delete()
            } catch (cleanupError: Exception) {
                error.addSuppressed(cleanupError)
            }
            throw error
        }
    }

    fun isExists(mediaId: String): DocumentFile? {
        val file = synchronized(fileIndexLock) { availableFilesById[mediaId] } ?: return null
        if (isUsableDownloadFile(file)) return file
        synchronized(fileIndexLock) {
            if (!partialFileIndex && availableFilesById[mediaId] === file) {
                availableFiles = availableFiles - file
                availableFilesById = availableFilesById - mediaId
            }
        }
        return null
    }

    fun getFilePathIfExists(mediaId: String): Uri? {
        return isExists(mediaId)?.uri
    }

    fun getMissingFiles(mediaId: List<Song>): List<Song> {
        val missingFiles = mediaId.toMutableSet()
        val result = getAvailableFiles(false)
        missingFiles.removeIf { f -> result.any { it.key == f.id } }
        return missingFiles.toList()
    }

    fun getAvailableFiles() = getAvailableFiles(true)

    fun getAvailableFiles(useCache: Boolean = true, checkActive: (() -> Unit)? = null): Map<String, Uri> {
        checkActive?.invoke()
        if (useCache) {
            return synchronized(fileIndexLock) {
                availableFilesById.mapValues { it.value.uri }
            }
        }

        val (generation, configuredCount, directories) = synchronized(fileIndexLock) {
            Triple(folderConfigurationGeneration, configuredDirs.size, allDirs)
        }
        ensureDirectoriesReadable(configuredCount, directories)
        val result = ArrayList<DocumentFile>()
        for (dir in directories) {
            scanDfRecursive(dir, result, scanHidden = true, failFast = true, checkActive = checkActive)
        }
        val indexed = result.mapNotNull { file ->
            checkActive?.invoke()
            val id = mediaIdFromDownloadFileName(file.name, previewChannel) ?: return@mapNotNull null
            if (isValidatedDownloadFile(file)) id to file else null
        }.distinctBy { it.first }.toMap()
        checkActive?.invoke()
        return synchronized(fileIndexLock) {
            if (previewChannel && (generation != folderConfigurationGeneration || allDirs !== directories)) {
                throw IOException("Download folders changed during scan")
            }
            partialFileIndex = false
            availableFiles = result.toSet()
            availableFilesById = indexed
            availableFilesById.mapValues { it.value.uri }
        }
    }

    fun getValidatedFilePathIfExists(mediaId: String): Uri? {
        val file = synchronized(fileIndexLock) { availableFilesById[mediaId] } ?: return null
        return try {
            file.uri.takeIf { isValidatedDownloadFile(file) }
        } catch (unavailable: IllegalStateException) {
            if (!previewChannel) throw unavailable
            // Some document providers throw when a previously indexed tree disappears.
            // Report uncertainty for this entry rather than abort the whole download list.
            throw IOException("Downloaded file metadata is unavailable", unavailable)
        } catch (invalidDocument: IllegalArgumentException) {
            if (!previewChannel) throw invalidDocument
            throw IOException("Downloaded file metadata is unavailable", invalidDocument)
        }
    }

    private fun isValidatedDownloadFile(file: DocumentFile): Boolean {
        if (file is TreeDocumentFileOt) {
            val columns = arrayOf(
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            val cursor = context.contentResolver.query(file.uri, columns, null, null, null)
                ?: throw IOException("Downloaded file metadata is unavailable")
            cursor.use {
                if (!it.moveToFirst() || it.isNull(0) || it.isNull(1)) {
                    throw IOException("Downloaded file metadata is incomplete")
                }
                if (!file.canRead()) throw IOException("Downloaded file is unreadable")
                val size = it.getLong(1)
                if (it.getString(0).isNullOrBlank() || size < 0) {
                    throw IOException("Downloaded file metadata is invalid")
                }
                return it.getString(0) != DocumentsContract.Document.MIME_TYPE_DIR && size > 0
            }
        }
        if (!file.canRead()) throw IOException("Downloaded file is unreadable")
        return isUsableDownloadFile(file)
    }

    fun ensureDirectoriesReadable() {
        val (configuredCount, directories) = synchronized(fileIndexLock) { configuredDirs.size to allDirs }
        ensureDirectoriesReadable(configuredCount, directories)
    }

    private fun ensureDirectoriesReadable(configuredCount: Int, directories: List<DocumentFile>) {
        if (configuredCount != 0 && configuredCount != directories.size) {
            throw IOException("A configured download directory is unavailable")
        }
        for (directory in directories) {
            if (!directory.exists() || !directory.isDirectory || !directory.canRead()) {
                throw IOException("A download directory is unreadable")
            }
        }
    }

    fun getMainDlStorageUsage(): Long {
        if (mainDir == null) return -1L
        val result = ArrayList<DocumentFile>()
        scanDfRecursive(mainDir!!, result, true)

        return result.filter { it.name != null }.sumOf { it.length() }
    }

    fun getTotalDlStorageUsage(): Long {
        if (allDirs.isEmpty()) return 0
        return synchronized(fileIndexLock) { availableFiles.sumOf { it.length() } }
    }

    fun getExtraDlStorageUsage(): Long {
        val dirs = allDirs.filter { it != mainDir }
        if (dirs.isEmpty()) return 0
        val result = ArrayList<DocumentFile>()
        for (dir in dirs) {
            scanDfRecursive(dir, result, true)
        }

        return result.filter { it.name != null }.sumOf { it.length() }
    }

    private fun addToFileIndex(mediaId: String, file: DocumentFile) {
        synchronized(fileIndexLock) {
            availableFiles = availableFiles + file
            availableFilesById = availableFilesById + (mediaId to file)
        }
    }

    private fun replaceFileIndex(files: Collection<DocumentFile>) {
        val indexedFiles = indexDownloadFiles(files, previewChannel)
        synchronized(fileIndexLock) {
            availableFiles = files.toSet()
            availableFilesById = indexedFiles
        }
    }

}

internal fun isUsableDownloadFile(file: DocumentFile): Boolean =
    file.isFile && file.exists() && file.canRead() && file.length() > 0L

internal fun indexDownloadFiles(files: Collection<DocumentFile>, previewChannel: Boolean = false): Map<String, DocumentFile> =
    files.asSequence()
        .filter(::isUsableDownloadFile)
        .mapNotNull { file -> mediaIdFromDownloadFileName(file.name, previewChannel)?.let { it to file } }
        .distinctBy { it.first }
        .toMap()

private val SAFE_DOWNLOAD_MEDIA_ID = Regex("[A-Za-z0-9_-]{1,64}")
private const val PREVIEW_FILE_ID_PREFIX = "otpreview-"

internal fun buildDownloadFileName(displayName: String?, mediaId: String, previewChannel: Boolean = false): String {
    require(SAFE_DOWNLOAD_MEDIA_ID.matches(mediaId)) { "Invalid download media ID" }
    val fileId = if (previewChannel) PREVIEW_FILE_ID_PREFIX + mediaId else mediaId
    val maxTitleLength = 120 - fileId.length - " [].mka".length
    val title = displayName.orEmpty()
        .map { character ->
            when {
                character in "\\/:*?\"<>|" || character.isISOControl() ||
                    Character.getType(character) == Character.FORMAT.toInt() -> '_'
                else -> character
            }
        }
        .joinToString("")
        .replace("..", "_")
        .trim(' ', '.', '_')
        .take(maxTitleLength)
        .ifBlank { "Download" }
    return "$title [$fileId].mka"
}

internal fun mediaIdFromDownloadFileName(fileName: String?, previewChannel: Boolean = false): String? {
    val name = fileName ?: return null
    if (!name.endsWith(".mka", ignoreCase = true)) return null
    val stem = name.dropLast(4)
    if (!stem.endsWith(']')) return null
    val openingBracket = stem.lastIndexOf(" [")
    if (openingBracket < 0 || openingBracket + 2 >= stem.lastIndex) return null
    val fileId = stem.substring(openingBracket + 2, stem.lastIndex)
    val mediaId = if (previewChannel) fileId.removePrefix(PREVIEW_FILE_ID_PREFIX) else fileId
    if (previewChannel != fileId.startsWith(PREVIEW_FILE_ID_PREFIX)) return null
    return mediaId.takeIf(SAFE_DOWNLOAD_MEDIA_ID::matches)
}
