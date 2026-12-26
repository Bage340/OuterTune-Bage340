package com.dd3boh.outertune.transfer

internal sealed interface LibraryExportTarget {
    val fileName: String

    data class Playlist(val id: String, override val fileName: String) : LibraryExportTarget
    data class Document(val document: TransferDocument, override val fileName: String) : LibraryExportTarget
    class FolderM3u(val encoded: ByteArray, override val fileName: String) : LibraryExportTarget
    data object Library : LibraryExportTarget {
        override val fileName = "outertune-library"
    }

    fun supports(format: TransferFormat): Boolean = when (this) {
        is FolderM3u -> format == TransferFormat.M3U8
        is Playlist -> true
        is Document -> format != TransferFormat.M3U8 || document.playlists.size == 1
        Library -> format != TransferFormat.M3U8
    }
}

internal fun String.safeTransferFileName(): String =
    replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(80).ifBlank { "playlist" }

internal class LibraryExportTask(val target: LibraryExportTarget, val format: TransferFormat) {
    val suggestedFileName: String
        get() = target.fileName + when (format) {
            TransferFormat.JSON -> ".json"
            TransferFormat.CSV -> ".csv"
            TransferFormat.M3U8 -> ".m3u8"
        }
}

internal sealed interface LibraryExportState {
    data object Idle : LibraryExportState
    data class Choosing(val target: LibraryExportTarget) : LibraryExportState
    data class Waiting(val task: LibraryExportTask) : LibraryExportState
    data class Writing(val task: LibraryExportTask) : LibraryExportState

    // Android may restore a picker result after process death. A format alone is not consent
    // to export any current playlist or library, and contains none of the previous data.
    data class Orphaned(val format: TransferFormat) : LibraryExportState
}

internal sealed interface LibraryExportResult {
    data object Ignored : LibraryExportResult
    data object Cancelled : LibraryExportResult
    data object Interrupted : LibraryExportResult
    data class Write(val task: LibraryExportTask) : LibraryExportResult
}

/** One picker slot, owned by the activity ViewModel, not by the originating Compose menu. */
internal class LibraryExportSession(restoredFormat: TransferFormat? = null) {
    var state: LibraryExportState =
        restoredFormat?.let { LibraryExportState.Orphaned(it) } ?: LibraryExportState.Idle
        private set

    fun offer(target: LibraryExportTarget): Boolean {
        if (state != LibraryExportState.Idle) return false
        state = LibraryExportState.Choosing(target)
        return true
    }

    fun dismissChoice() {
        if (state is LibraryExportState.Choosing) state = LibraryExportState.Idle
    }

    fun choose(format: TransferFormat): LibraryExportTask? {
        val target = (state as? LibraryExportState.Choosing)?.target ?: return null
        if (!target.supports(format)) return null
        return LibraryExportTask(target, format).also { state = LibraryExportState.Waiting(it) }
    }

    fun receive(format: TransferFormat, hasDocument: Boolean): LibraryExportResult {
        return when (val current = state) {
            is LibraryExportState.Waiting -> {
                if (current.task.format != format) return LibraryExportResult.Ignored
                if (hasDocument) {
                    state = LibraryExportState.Writing(current.task)
                    LibraryExportResult.Write(current.task)
                } else {
                    state = LibraryExportState.Idle
                    LibraryExportResult.Cancelled
                }
            }
            is LibraryExportState.Orphaned -> {
                if (current.format != format) return LibraryExportResult.Ignored
                state = LibraryExportState.Idle
                if (hasDocument) LibraryExportResult.Interrupted else LibraryExportResult.Cancelled
            }
            else -> LibraryExportResult.Ignored
        }
    }

    fun launchFailed(task: LibraryExportTask): Boolean {
        if ((state as? LibraryExportState.Waiting)?.task !== task) return false
        state = LibraryExportState.Idle
        return true
    }

    fun finish(task: LibraryExportTask): Boolean {
        if ((state as? LibraryExportState.Writing)?.task !== task) return false
        state = LibraryExportState.Idle
        return true
    }
}
