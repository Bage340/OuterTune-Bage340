package com.dd3boh.outertune.viewmodels

import android.content.Context
import android.net.Uri
import androidx.annotation.MainThread
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.transfer.AndroidLocalReferenceAccess
import com.dd3boh.outertune.transfer.ExportReadback
import com.dd3boh.outertune.transfer.LibraryExportResult
import com.dd3boh.outertune.transfer.LibraryExportSession
import com.dd3boh.outertune.transfer.LibraryExportState
import com.dd3boh.outertune.transfer.LibraryExportTarget
import com.dd3boh.outertune.transfer.LibraryExportTask
import com.dd3boh.outertune.transfer.TransferCodec
import com.dd3boh.outertune.transfer.TransferFormat
import com.dd3boh.outertune.transfer.TransferRepository
import com.dd3boh.outertune.transfer.safeTransferFileName
import com.dd3boh.outertune.transfer.writeAndVerifyLibraryExport
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

internal enum class LibraryExportNotice { VERIFIED, UNVERIFIED, DIFFERENT, FAILED }

@HiltViewModel
internal class LibraryExportViewModel @Inject constructor(
    private val database: MusicDatabase,
    @ApplicationContext private val context: Context,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val restoredPhase = savedStateHandle.get<String>(PENDING_PHASE)
    private val session = LibraryExportSession(TransferFormat.entries.firstOrNull { it.name == restoredPhase })
    private val mutableState = MutableStateFlow(session.state)
    val state = mutableState.asStateFlow()
    private val mutableNotice = MutableStateFlow<LibraryExportNotice?>(
        if (restoredPhase == WRITING) LibraryExportNotice.FAILED else null,
    )
    val notice = mutableNotice.asStateFlow()
    private var folderPreparation: Job? = null

    init {
        // A restored write has no recoverable URI or contents. Never replay it.
        if (restoredPhase == WRITING) clearPendingPhase()
    }

    @MainThread
    fun offer(target: LibraryExportTarget) {
        if (folderPreparation?.isActive == true) return
        publishOffer(target)
    }

    @MainThread
    fun offerFolderM3u(folderPath: String, title: String) {
        if (session.state != LibraryExportState.Idle || folderPreparation?.isActive == true) return
        mutableNotice.value = null
        folderPreparation = viewModelScope.launch {
            try {
                val encoded = repository().exportFolderM3u(folderPath, title)
                publishOffer(LibraryExportTarget.FolderM3u(encoded, title.safeTransferFileName()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // There is no selected destination yet, so a failed preparation creates no file.
                mutableNotice.value = LibraryExportNotice.FAILED
            }
        }
    }

    private fun publishOffer(target: LibraryExportTarget) {
        if (session.offer(target)) {
            mutableNotice.value = null
            mutableState.value = session.state
        }
    }

    @MainThread
    fun dismissChoice() {
        session.dismissChoice()
        mutableState.value = session.state
    }

    @MainThread
    fun choose(format: TransferFormat): LibraryExportTask? {
        val task = session.choose(format) ?: return null
        // Never put playlist IDs, document contents, a filename, or a destination URI in the Bundle.
        savedStateHandle[PENDING_PHASE] = task.format.name
        mutableState.value = session.state
        return task
    }

    @MainThread
    fun launchFailed(task: LibraryExportTask) {
        if (session.launchFailed(task)) {
            clearPendingPhase()
            mutableState.value = session.state
            mutableNotice.value = LibraryExportNotice.FAILED
        }
    }

    @MainThread
    fun receive(format: TransferFormat, uri: Uri?) {
        val result = session.receive(format, uri != null)
        if (result == LibraryExportResult.Ignored) return
        if (result is LibraryExportResult.Write) {
            savedStateHandle[PENDING_PHASE] = WRITING
        } else {
            clearPendingPhase()
        }
        mutableState.value = session.state
        when (result) {
            is LibraryExportResult.Write -> write(result.task, requireNotNull(uri))
            LibraryExportResult.Interrupted -> mutableNotice.value = LibraryExportNotice.FAILED
            LibraryExportResult.Cancelled, LibraryExportResult.Ignored -> Unit
        }
    }

    @MainThread
    fun dismissNotice() {
        mutableNotice.value = null
    }

    private fun clearPendingPhase() {
        savedStateHandle.remove<String>(PENDING_PHASE)
    }

    private fun write(task: LibraryExportTask, uri: Uri) {
        viewModelScope.launch {
            var outcome: LibraryExportNotice? = null
            try {
                val checked = withContext(Dispatchers.IO) {
                    val bytes = when (val target = task.target) {
                        is LibraryExportTarget.Document -> TransferCodec.encode(task.format, target.document)
                        is LibraryExportTarget.FolderM3u -> target.encoded
                        is LibraryExportTarget.Playlist -> repository().export(task.format, listOf(target.id), includeLibrary = false)
                        LibraryExportTarget.Library -> repository().export(task.format)
                    }
                    val resolver = context.contentResolver
                    writeAndVerifyLibraryExport(
                        bytes = bytes,
                        openOutput = { resolver.openOutputStream(uri, "w") },
                        openReadback = { resolver.openInputStream(uri) },
                    )
                }
                outcome = when (checked) {
                    ExportReadback.VERIFIED -> LibraryExportNotice.VERIFIED
                    ExportReadback.UNAVAILABLE -> LibraryExportNotice.UNVERIFIED
                    ExportReadback.DIFFERENT -> LibraryExportNotice.DIFFERENT
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed provider, missing playlist, or write error is not a successful export.
                outcome = LibraryExportNotice.FAILED
            } finally {
                if (session.finish(task)) {
                    clearPendingPhase()
                    mutableState.value = session.state
                    if (outcome != null) mutableNotice.value = outcome
                }
            }
        }
    }

    private fun repository(): TransferRepository =
        TransferRepository(database, AndroidLocalReferenceAccess(context))

    private companion object {
        const val PENDING_PHASE = "libraryExportPendingPhase"
        const val WRITING = "writing"
    }
}
