package com.dd3boh.outertune.viewmodels

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.R
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.extensions.div
import com.dd3boh.outertune.extensions.zipInputStream
import com.dd3boh.outertune.playback.MusicService
import com.dd3boh.outertune.utils.BackupReadback
import com.dd3boh.outertune.utils.PreparedRestoreArchive
import com.dd3boh.outertune.utils.RestoreFileReplacement
import com.dd3boh.outertune.utils.stageBackupArchive
import com.dd3boh.outertune.utils.deleteDatabaseFiles
import com.dd3boh.outertune.utils.deleteDatabaseSidecars
import com.dd3boh.outertune.utils.installRestoredFiles
import com.dd3boh.outertune.utils.prepareRestoreArchive
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.utils.validateRestoreSettings
import com.dd3boh.outertune.utils.writeAndVerifyBackup
import com.dd3boh.outertune.utils.writeBackupDatabase
import com.dd3boh.outertune.utils.stopSettingsDataStoreForRestore
import com.dd3boh.outertune.utils.validateBackupDatabase
import com.dd3boh.outertune.utils.requireCompleteCheckpoint
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import javax.inject.Inject
import kotlin.system.exitProcess

internal enum class BackupExportStatus { SAVING, VERIFIED, SAVED_UNVERIFIED, SAVED_DIFFERENT, WRITE_FAILED }

@HiltViewModel
class BackupRestoreViewModel @Inject constructor(
    @ApplicationContext val context: Context,
    val database: MusicDatabase,
) : ViewModel() {
    val TAG = BackupRestoreViewModel::class.simpleName.toString()
    private val operationMutex = Mutex()
    private val mutableBackupStatus = MutableStateFlow<BackupExportStatus?>(null)
    internal val backupStatus = mutableBackupStatus.asStateFlow()
    private val previewRestoreSelection = PreviewRestoreSelection()
    internal val restoreReview = previewRestoreSelection.stage

    fun backup(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            operationMutex.withLock {
                mutableBackupStatus.value = BackupExportStatus.SAVING
                try {
                    val resolver = context.applicationContext.contentResolver
                    val checked = writeAndVerifyBackup(
                        openOutput = { resolver.openOutputStream(uri) },
                        openReadback = { resolver.openInputStream(uri) },
                    ) { outputStream ->
                        outputStream.setLevel(Deflater.BEST_COMPRESSION)
                        outputStream.putNextEntry(ZipEntry(SETTINGS_FILENAME))
                        val settings = context.filesDir / "datastore" / SETTINGS_FILENAME
                        if (settings.isFile) settings.inputStream().use { it.copyTo(outputStream) }
                        outputStream.closeEntry()
                        writeBackupDatabase(database, outputStream)
                    }
                    mutableBackupStatus.value = when (checked) {
                        BackupReadback.VERIFIED -> BackupExportStatus.VERIFIED
                        BackupReadback.UNAVAILABLE -> BackupExportStatus.SAVED_UNVERIFIED
                        BackupReadback.DIFFERENT -> BackupExportStatus.SAVED_DIFFERENT
                    }
                } catch (cancelled: CancellationException) {
                    mutableBackupStatus.value = null
                    throw cancelled
                } catch (_: Exception) {
                    Log.w(TAG, "Backup write failed")
                    mutableBackupStatus.value = BackupExportStatus.WRITE_FAILED
                }
            }
        }
    }

    private fun reviewRestore(uri: Uri) {
        val pick = previewRestoreSelection.startPick() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            pick.retired?.discard()
            operationMutex.withLock {
                if (!previewRestoreSelection.isReading(pick.reading)) return@withLock
                var draft: PreparedRestoreArchive? = null
                try {
                    val archive = prepareRestoreArchive(context, uri) {
                        if (!previewRestoreSelection.isReading(pick.reading)) {
                            throw CancellationException("Restore selection changed")
                        }
                    }
                    draft = archive
                    currentCoroutineContext().ensureActive()
                    if (previewRestoreSelection.prepared(pick.reading, archive)) draft = null
                } catch (cancelled: CancellationException) {
                    previewRestoreSelection.cancelReading(pick.reading)
                    throw cancelled
                } catch (_: Exception) {
                    previewRestoreSelection.unavailable(pick.reading)
                } finally {
                    draft?.discard()
                }
            }
        }
    }

    internal fun dismissRestoreReview(request: Long) {
        previewRestoreSelection.dismiss(request)?.let { abandoned ->
            viewModelScope.launch(Dispatchers.IO) { abandoned.discard() }
        }
    }

    internal fun confirmReviewedRestore(request: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val commit = previewRestoreSelection.confirm(request) ?: return@launch
            var restartRequired = false
            try {
                operationMutex.withLock {
                    val result = runCatching {
                        if (!commit.archive.stillMatches()) throw IOException("Reviewed backup changed")
                        applyRestoreFiles(commit.archive.database, commit.archive.settings) { restartRequired = true }
                        RestoreResult.SUCCESS
                    }
                    // Finish any now-orphaned staging before the explicit process handoff.
                    commit.archive.discard()
                    if (!restartRequired && result.isFailure) {
                        previewRestoreSelection.cannotApply(commit.applying)
                        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                        return@withLock
                    }
                    finishRestore(result, restartRequired, reportDetails = false)
                }
            } finally {
                // Also covers cancellation while waiting for the operation mutex.
                commit.archive.discard()
                if (!restartRequired) previewRestoreSelection.cannotApply(commit.applying)
            }
        }
    }

    override fun onCleared() {
        restoreReview.value?.let { previewRestoreSelection.dismiss(it.request)?.discard() }
        super.onCleared()
    }

    fun restore(uri: Uri) {
        if (BuildConfig.FLAVOR.startsWith("preview")) {
            reviewRestore(uri)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            operationMutex.withLock { restoreFromBackup(uri) }
        }
    }

    private suspend fun restoreFromBackup(uri: Uri) {
        var restartRequired = false
        val result = runCatching {
            val stagedDatabase = context.getDatabasePath(InternalDatabase.TEST_DB_NAME)
            val settingsFile = context.filesDir / "datastore" / SETTINGS_FILENAME
            val settingsDirectory = requireNotNull(settingsFile.parentFile)
            settingsDirectory.mkdirs()
            val stagedSettings = settingsDirectory.resolve("restore-staged.preferences_pb")
            stagedDatabase.parentFile?.mkdirs()
            deleteDatabaseFiles(stagedDatabase)
            if (stagedSettings.exists() && !stagedSettings.delete()) {
                throw IOException("Unable to clear staged settings")
            }

            val backupStream = context.applicationContext.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open backup")
            val restoreContext = currentCoroutineContext()
            val settingsFound = backupStream.use {
                it.zipInputStream().use { inputStream ->
                    stageBackupArchive(inputStream, stagedDatabase, stagedSettings) { restoreContext.ensureActive() }
                }
            }
            if (settingsFound) validateRestoreSettings(stagedSettings)

            if (!validateBackupDatabase(context, stagedDatabase)) {
                deleteDatabaseFiles(stagedDatabase)
                if (stagedSettings.exists() && !stagedSettings.delete()) {
                    Log.w(TAG, "Unable to delete staged settings after validation failure")
                }
                return@runCatching RestoreResult.INCOMPATIBLE
            }

            applyRestoreFiles(stagedDatabase, stagedSettings.takeIf { settingsFound }) { restartRequired = true }
            RestoreResult.SUCCESS
        }
        finishRestore(result, restartRequired, reportDetails = true)
    }

    private suspend fun applyRestoreFiles(stagedDatabase: File, stagedSettings: File?, beforeInstall: () -> Unit) {
        Log.i(TAG, "Validated database backup; starting restore")
        val settingsFile = context.filesDir / "datastore" / SETTINGS_FILENAME
        val targetDatabase = File(
            requireNotNull(database.openHelper.writableDatabase.path) { "Open database has no filesystem path" },
        )
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            // Once history has been sealed, restart even if the remaining preflight fails.
            // This opens the unchanged old database with a fresh writer in that failure case.
            beforeInstall()
            if (!database.sealListeningWritesForRestore().await()) {
                throw IOException("Unable to finish listening history before restore")
            }
            requireCompleteCheckpoint(database)
            stopSettingsDataStoreForRestore()
            database.close()
            deleteDatabaseSidecars(targetDatabase)
            installRestoredFiles(
                buildList {
                    add(RestoreFileReplacement(stagedDatabase, targetDatabase))
                    if (stagedSettings != null) add(RestoreFileReplacement(stagedSettings, settingsFile))
                },
            )
        }
    }

    private suspend fun finishRestore(result: Result<RestoreResult>, restartRequired: Boolean, reportDetails: Boolean) {
        withContext(NonCancellable + Dispatchers.Main) {
            result.exceptionOrNull()?.takeUnless { it is CancellationException }?.let {
                if (reportDetails) reportException(it) else Log.w(TAG, "Unable to apply reviewed backup")
                Toast.makeText(context, R.string.restore_failed, Toast.LENGTH_SHORT).show()
            }
            if (result.getOrNull() == RestoreResult.INCOMPATIBLE) {
                Log.e(TAG, "Incompatible database, aborting restore")
                Toast.makeText(
                    context,
                    context.getString(R.string.err_restore_incompatible_database),
                    Toast.LENGTH_SHORT
                ).show()
            }

            if (restartRequired) {
                val stopIntent = Intent(context, MusicService::class.java)
                context.stopService(stopIntent)
                if (BuildConfig.FLAVOR.startsWith("preview")) {
                    // Starting an Activity in this retired process and immediately exiting it
                    // need not start a fresh Android process. Preview offers an explicit launcher
                    // handoff instead, described before the user confirms the selected archive.
                    if (result.getOrNull() == RestoreResult.SUCCESS) {
                        Toast.makeText(context, R.string.restart_to_apply_changes, Toast.LENGTH_LONG).show()
                    }
                } else {
                    val startIntent = Intent(context, MainActivity::class.java)
                    startIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(startIntent)
                }
                exitProcess(0)
            }
        }
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
    }

    companion object {
        const val SETTINGS_FILENAME = "settings.preferences_pb"
    }

    private enum class RestoreResult { SUCCESS, INCOMPATIBLE }
}
