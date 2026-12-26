package com.dd3boh.outertune.utils

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.extensions.zipInputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

internal data class RestoreArchiveOverview(
    val tracks: Long,
    val queues: Long,
    val historyEntries: Long,
    val schema: Int,
    val includesSettings: Boolean,
)

/** Only private, immutable-for-this-review staging files, never the chosen external URI. */
internal class PreparedRestoreArchive(
    val database: File,
    val settings: File?,
    val overview: RestoreArchiveOverview,
    private val databaseWitness: RestoreFileWitness,
    private val settingsWitness: RestoreFileWitness?,
) {
    suspend fun stillMatches(): Boolean {
        if (!databaseWitness.matches(database)) return false
        return if (settings == null) settingsWitness == null
        else settingsWitness?.matches(settings) == true
    }

    fun discard() {
        runCatching { deleteDatabaseFiles(database) }
        runCatching { settings?.delete() }
    }
}

internal class RestoreFileWitness(private val size: Long, private val sha: ByteArray) {
    suspend fun matches(file: File): Boolean {
        if (!file.isFile || file.length() != size) return false
        val current = readRestoreFileWitness(file)
        return current.size == size && current.sha.contentEquals(sha)
    }
}

internal suspend fun readRestoreFileWitness(file: File): RestoreFileWitness {
    val context = currentCoroutineContext()
    context.ensureActive()
    val expectedLength = file.length()
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(32 * 1024)
    var count = 0L
    file.inputStream().use { input ->
        while (true) {
            context.ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0 || count > expectedLength - n) throw IOException("Reviewed backup changed")
            digest.update(buffer, 0, n)
            count += n
        }
    }
    context.ensureActive()
    if (count != expectedLength || file.length() != expectedLength) throw IOException("Reviewed backup changed")
    return RestoreFileWitness(count, digest.digest())
}

private const val REVIEW_PREFIX = "preview-restore-review-"
private const val REVIEW_SETTINGS_SUFFIX = ".preferences_pb"

private fun createReviewStage(directory: File, suffix: String): File {
    val id = UUID.randomUUID().toString().replace("-", "")
    return File(directory, "$REVIEW_PREFIX$id$suffix").also {
        if (!it.createNewFile()) throw IOException("Unable to create private review staging")
    }
}

private fun previewRestoreDatabaseDirectory(context: Context): File =
    requireNotNull(context.getDatabasePath(InternalDatabase.TEST_DB_NAME).parentFile)

private fun previewRestoreSettingsDirectory(context: Context): File = File(context.filesDir, "datastore")

/** After existing live restore recovery, retire only leftovers of previous Preview selections. */
internal fun removeAbandonedPreviewRestoreReviews(context: Context) {
    fun clean(directory: File, expectedName: Regex) {
        try {
            val root = directory.canonicalFile
            directory.listFiles()?.forEach { file ->
                if (expectedName.matches(file.name) && file.isFile &&
                    file.canonicalFile == File(root, file.name)
                ) file.delete()
            }
        } catch (_: IOException) {
            // A leftover review must not prevent the live database opening.
        } catch (_: SecurityException) {
        }
    }
    clean(previewRestoreDatabaseDirectory(context), Regex("preview-restore-review-[a-f0-9]{32}\\.db(?:-wal|-shm|-journal)?"))
    clean(previewRestoreSettingsDirectory(context), Regex("preview-restore-review-[a-f0-9]{32}\\.preferences_pb"))
}

internal suspend fun prepareRestoreArchive(
    context: Context,
    uri: Uri,
    checkSelection: () -> Unit,
): PreparedRestoreArchive {
    val dbDir = previewRestoreDatabaseDirectory(context)
    val settingsDir = previewRestoreSettingsDirectory(context)
    dbDir.mkdirs()
    settingsDir.mkdirs()
    checkSelection()
    val stagedDatabase = createReviewStage(dbDir, ".db")
    var reservedSettings: File? = null
    var keep = false
    try {
        val stagedSettings = createReviewStage(settingsDir, REVIEW_SETTINGS_SUFFIX)
        reservedSettings = stagedSettings
        val readContext = currentCoroutineContext()
        readContext.ensureActive()
        checkSelection()
        val input = context.applicationContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to read selected backup")
        val settingsFound = input.zipInputStream().use { archive ->
            stageBackupArchive(archive, stagedDatabase, stagedSettings) {
                readContext.ensureActive()
                checkSelection()
            }
        }
        checkSelection()
        if (settingsFound) validateRestoreSettings(stagedSettings)
        if (!validateBackupDatabase(context, stagedDatabase)) throw IOException("Backup is incompatible")
        checkSelection()
        val settings = stagedSettings.takeIf { settingsFound }
        if (settings == null && !stagedSettings.delete()) throw IOException("Unable to retire empty settings staging")
        val overview = readRestoreArchiveOverview(stagedDatabase, settings != null)
        deleteDatabaseSidecars(stagedDatabase)
        val databaseWitness = readRestoreFileWitness(stagedDatabase)
        val settingsWitness = settings?.let { readRestoreFileWitness(it) }
        checkSelection()
        val prepared = PreparedRestoreArchive(stagedDatabase, settings, overview, databaseWitness, settingsWitness)
        keep = true
        return prepared
    } finally {
        if (!keep) {
            runCatching { deleteDatabaseFiles(stagedDatabase) }
            runCatching { reservedSettings?.delete() }
        }
    }
}

internal fun readRestoreArchiveOverview(database: File, includesSettings: Boolean): RestoreArchiveOverview =
    SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY).use { sqlite ->
        if (sqlite.version != MusicDatabase.MUSIC_DATABASE_VERSION) throw IOException("Reviewed backup is incompatible")
        fun count(query: String): Long = sqlite.rawQuery(query, null).use {
            if (!it.moveToFirst()) throw IOException("Missing reviewed backup count")
            it.getLong(0)
        }
        RestoreArchiveOverview(
            tracks = count("SELECT COUNT(*) FROM song"),
            queues = count("SELECT COUNT(*) FROM queue"),
            historyEntries = count("SELECT COUNT(*) FROM event WHERE countsAsHistory = 1"),
            schema = sqlite.version,
            includesSettings = includesSettings,
        )
    }
