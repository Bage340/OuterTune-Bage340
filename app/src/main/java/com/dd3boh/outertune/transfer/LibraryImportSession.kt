package com.dd3boh.outertune.transfer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class LibraryImportChoices(
    val tracks: Boolean = true,
    val playlists: Boolean = true,
    val history: Boolean = false,
    val manualLyrics: Boolean = false,
) {
    val hasScope: Boolean get() = tracks || playlists || history || manualLyrics
    fun select(review: TransferImportPreview): TransferImportPreview =
        review.foreignCategories(tracks, playlists, history, manualLyrics)
}

internal data class LibraryImportConsent(val ticket: Long, val revision: Long)

internal sealed interface LibraryImportState {
    data object Idle : LibraryImportState
    data class Pick(val ticket: Long, val launched: Boolean = false) : LibraryImportState
    data class Read(val ticket: Long) : LibraryImportState
    data class Review(
        val consent: LibraryImportConsent,
        val original: TransferImportPreview,
        val choices: LibraryImportChoices = LibraryImportChoices(),
    ) : LibraryImportState
    data class Write(val ticket: Long) : LibraryImportState
    data class Result(val result: TransferImportResult, val choices: LibraryImportChoices) : LibraryImportState
    data class Failed(val detail: String?) : LibraryImportState
}

/** One owner per import surface, called on its main/UI scope. No file bytes or consent are saveable. */
internal class LibraryImportSession(
    private val scope: CoroutineScope,
    private val commit: suspend (TransferImportPreview) -> TransferImportResult,
) {
    private val current = MutableStateFlow<LibraryImportState>(LibraryImportState.Idle)
    val state = current.asStateFlow()
    private var nextTicket = 0L
    private var job: Job? = null
    private var suppressWriteResult: Long? = null

    fun requestPicker() {
        if (current.value == LibraryImportState.Idle) current.value = LibraryImportState.Pick(++nextTicket)
    }

    fun markPickerLaunched(ticket: Long): Boolean {
        val pick = current.value as? LibraryImportState.Pick ?: return false
        if (pick.ticket != ticket || pick.launched) return false
        current.value = pick.copy(launched = true)
        return true
    }

    fun pickerLaunchFailed(ticket: Long) {
        val pick = current.value as? LibraryImportState.Pick ?: return
        if (pick.ticket == ticket) current.value = LibraryImportState.Failed(null)
    }

    fun pickerResult(ticket: Long, load: (suspend () -> TransferImportPreview)?) {
        val pick = current.value as? LibraryImportState.Pick ?: return
        if (pick.ticket != ticket || !pick.launched) return
        if (load == null) {
            current.value = LibraryImportState.Idle
            return
        }
        val phase = LibraryImportState.Read(ticket)
        current.value = phase
        startOperation {
            try {
                val preview = load()
                ensureActive()
                if (current.value == phase) {
                    current.value = LibraryImportState.Review(LibraryImportConsent(ticket, 0), preview)
                }
            } catch (cancelled: CancellationException) {
                if (current.value == phase) current.value = LibraryImportState.Idle
                throw cancelled
            } catch (failure: Exception) {
                if (current.value == phase) current.value = LibraryImportState.Failed(failure.previewError())
            }
        }
    }

    fun change(consent: LibraryImportConsent, choices: LibraryImportChoices) {
        val review = current.value as? LibraryImportState.Review ?: return
        if (review.consent != consent || review.original.foreignSource == null || review.choices == choices) return
        current.value = review.copy(consent = consent.copy(revision = consent.revision + 1), choices = choices)
    }

    fun confirm(consent: LibraryImportConsent) {
        val review = current.value as? LibraryImportState.Review ?: return
        if (review.consent != consent || !review.choices.hasScope) return
        val phase = LibraryImportState.Write(consent.ticket)
        current.value = phase // The first valid confirmation owns the write before launching it.
        startOperation {
            val next = try {
                val result = commit(review.choices.select(review.original))
                ensureActive()
                LibraryImportState.Result(result, review.choices)
            } catch (cancelled: CancellationException) {
                if (current.value == phase) current.value = LibraryImportState.Idle
                throw cancelled
            } catch (failure: Exception) {
                LibraryImportState.Failed(failure.previewError())
            }
            if (current.value == phase) {
                current.value = if (suppressWriteResult == consent.ticket) LibraryImportState.Idle else next
            }
            if (suppressWriteResult == consent.ticket) suppressWriteResult = null
        }
    }

    fun dismiss() {
        if (current.value is LibraryImportState.Write) return
        current.value = LibraryImportState.Idle
        job?.cancel()
        job = null
    }

    fun onScreenDisposed(changingConfiguration: Boolean) {
        if (changingConfiguration) return
        val write = current.value as? LibraryImportState.Write
        if (write != null) suppressWriteResult = write.ticket else dismiss()
    }

    private fun startOperation(action: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) {
        val started = scope.launch(start = CoroutineStart.LAZY) {
            try {
                action()
            } finally {
                if (job === coroutineContext[Job]) job = null
            }
        }
        job = started
        started.start()
    }

    private fun Exception.previewError(): String? = (this as? TransferException)?.message?.take(240)
}
