package com.dd3boh.outertune.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class DuplicateReviewPhase { IDLE, DISCOVERING, REVIEWING, COMPLETED, CANCELLED, FAILED }

internal data class DuplicateReviewPresentation(
    val result: DuplicateReviewResult,
    val tracksById: Map<String, DuplicateReviewTrack>,
)

internal data class DuplicateReviewProgress(
    val phase: DuplicateReviewPhase = DuplicateReviewPhase.IDLE,
    val accepted: DuplicateReviewPresentation? = null,
    val failure: Exception? = null,
    val resultsOpen: Boolean = false,
    val expandedGroupId: String? = null,
)

internal class DuplicateReviewController(
    private val scope: CoroutineScope,
    private val loadSnapshot: suspend () -> List<DuplicateReviewTrack>,
    private val review: suspend (List<DuplicateReviewTrack>) -> DuplicateReviewResult = { reviewDuplicateTrackCandidates(it) },
    private val beforeSuccessPublication: () -> Unit = {},
) {
    private class Request {
        lateinit var job: Job
        var cancelled = false
        var terminal = false
    }

    private val lock = Any()
    private var current: Request? = null
    private var closed = false
    private val mutableProgress = MutableStateFlow(DuplicateReviewProgress())
    val progress = mutableProgress.asStateFlow()

    fun start(): Boolean = synchronized(lock) {
        if (closed || current != null || !scope.isActive) return false
        val request = Request()
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val tracks = withContext(Dispatchers.IO) { loadSnapshot() }
                currentCoroutineContext().ensureActive()
                if (!publish(request) { it.copy(phase = DuplicateReviewPhase.REVIEWING) }) return@launch
                val presentation = withContext(Dispatchers.Default) {
                    val result = review(tracks)
                    currentCoroutineContext().ensureActive()
                    val needed = result.groups.flatMap { it.songIds }.toHashSet()
                    val visible = tracks.asSequence().filter { it.id in needed }.associateBy { it.id }
                    check(visible.keys.containsAll(needed))
                    DuplicateReviewPresentation(result, visible)
                }
                currentCoroutineContext().ensureActive()
                beforeSuccessPublication()
                publish(request, terminal = true) { state ->
                    state.copy(
                        phase = DuplicateReviewPhase.COMPLETED,
                        accepted = presentation,
                        expandedGroupId = state.expandedGroupId?.takeIf { id -> presentation.result.groups.any { it.id == id } },
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                publish(request, terminal = true) { it.copy(phase = DuplicateReviewPhase.FAILED, failure = failure) }
            }
        }
        request.job = next
        current = request
        // Only the state holds the last accepted snapshot; requests never retain an older copy.
        mutableProgress.value = mutableProgress.value.copy(phase = DuplicateReviewPhase.DISCOVERING, failure = null)
        next.invokeOnCompletion { cause ->
            synchronized(lock) {
                if (current === request) {
                    current = null
                    if (!request.terminal && (request.cancelled || cause is CancellationException)) {
                        mutableProgress.value = mutableProgress.value.copy(phase = DuplicateReviewPhase.CANCELLED)
                    }
                }
            }
        }
        next.start()
        true
    }

    private fun publish(
        request: Request,
        terminal: Boolean = false,
        update: (DuplicateReviewProgress) -> DuplicateReviewProgress,
    ): Boolean = synchronized(lock) {
        if (closed || current !== request || request.cancelled || request.terminal || !request.job.isActive) {
            return@synchronized false
        }
        if (terminal) request.terminal = true
        mutableProgress.value = update(mutableProgress.value)
        true
    }

    fun openResults() = synchronized(lock) {
        val state = mutableProgress.value
        if (!closed && state.accepted != null && !state.resultsOpen) {
            mutableProgress.value = state.copy(resultsOpen = true)
        }
    }

    fun dismissResults() = synchronized(lock) {
        val state = mutableProgress.value
        if (state.resultsOpen) mutableProgress.value = state.copy(resultsOpen = false, expandedGroupId = null)
    }

    fun toggleGroup(presentation: DuplicateReviewPresentation, id: String) = synchronized(lock) {
        val state = mutableProgress.value
        if (!closed && state.resultsOpen && state.accepted === presentation && presentation.result.groups.any { it.id == id }) {
            mutableProgress.value = state.copy(expandedGroupId = id.takeUnless { state.expandedGroupId == id })
        }
    }

    fun cancel() {
        val cancel = synchronized(lock) {
            val request = current ?: return
            if (request.terminal || request.cancelled) return
            request.cancelled = true
            request.job
        }
        cancel.cancel()
    }

    /** Navigation owner was removed; late work must not publish into this closed screen. */
    fun close() {
        val cancel = synchronized(lock) {
            if (closed) return
            closed = true
            val request = current
            current = null
            mutableProgress.value = DuplicateReviewProgress()
            request?.job
        }
        cancel?.cancel()
    }
}
