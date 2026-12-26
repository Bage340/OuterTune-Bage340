package com.dd3boh.outertune.viewmodels

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.models.ItemsPage
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.BrowseEndpoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

private const val MAX_ARTIST_ITEMS_PAGES = 1_000
private const val MAX_ARTIST_ITEMS_ROWS = 100_000
private const val ARTIST_ITEMS_REQUEST_TIMEOUT_MS = 20_000L

internal enum class ArtistItemsLoadPhase { LOADING, READY, LOADING_MORE, EMPTY, PARTIAL, ERROR, LIMIT, OUTDATED }

internal data class ArtistItemsLoadState(
    val phase: ArtistItemsLoadPhase = ArtistItemsLoadPhase.LOADING,
    val initial: Boolean = true,
) {
    val canRetry: Boolean get() = phase == ArtistItemsLoadPhase.PARTIAL || phase == ArtistItemsLoadPhase.ERROR || phase == ArtistItemsLoadPhase.OUTDATED
}

@HiltViewModel
class ArtistItemsViewModel internal constructor(
    savedStateHandle: SavedStateHandle,
    private val maxPages: Int,
    private val maxItems: Int,
) : ViewModel() {
    @Inject constructor(savedStateHandle: SavedStateHandle) : this(savedStateHandle, MAX_ARTIST_ITEMS_PAGES, MAX_ARTIST_ITEMS_ROWS)

    private val endpoint = BrowseEndpoint(
        browseId = requireNotNull(savedStateHandle.get<String>("browseId")),
        params = savedStateHandle.get<String>("params"),
    )
    private val continuationMutex = Mutex()
    private val consumedContinuations = mutableSetOf<String>()
    private var acceptedPages = 0
    private var acceptedRows = 0L
    private var sectionRequests = 0
    private var contextGeneration = YouTube.artistCatalogContextGeneration.value

    // Excludes the long-lived context observer; useful to wait for the real request in tests.
    internal val requestInFlight: Boolean get() = continuationMutex.isLocked

    val title = MutableStateFlow("")
    val itemsPage = MutableStateFlow<ItemsPage?>(null)
    internal val loadState = MutableStateFlow(ArtistItemsLoadState())
    internal val shownContextGeneration = MutableStateFlow<Long?>(null)

    init {
        require(maxPages in 1..MAX_ARTIST_ITEMS_PAGES && maxItems in 1..MAX_ARTIST_ITEMS_ROWS)
        viewModelScope.launch {
            YouTube.artistCatalogContextGeneration.collect { generation ->
                if (contextGeneration != generation) markOutdated()
            }
        }
        loadInitial(loadState.value, contextGeneration)
    }

    private fun markOutdated() {
        loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.OUTDATED)
        sectionRequests = 0
    }

    private fun hasCurrentContext(generation: Long): Boolean {
        if (generation == YouTube.artistCatalogContextGeneration.value) return true
        markOutdated()
        return false
    }

    private fun loadInitial(expected: ArtistItemsLoadState, generation: Long) {
        viewModelScope.launch {
            continuationMutex.withLock {
                if (loadState.value !== expected || !hasCurrentContext(generation)) return@withLock
                contextGeneration = generation
                if (sectionRequests >= 2 * maxPages) {
                    loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.LIMIT)
                    return@withLock
                }
                sectionRequests++
                val previous = itemsPage.value
                loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.LOADING)
                val result = withTimeoutOrNull(ARTIST_ITEMS_REQUEST_TIMEOUT_MS) {
                    YouTube.artistItems(endpoint, expectedArtistContext = generation)
                }
                currentCoroutineContext().ensureActive()
                if (!hasCurrentContext(generation)) return@withLock
                val page = result?.getOrNull()
                if (page == null) {
                    loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.ERROR)
                    Log.w("ArtistItems", "Artist section request failed or timed out")
                    return@withLock
                }
                if (itemsPage.value !== previous) {
                    loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.READY, initial = false)
                    return@withLock
                }
                if (page.items.size > maxItems) {
                    loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.LIMIT)
                    return@withLock
                }
                // No recognized rows in an incomplete retry does not invalidate
                // already shown positives for this exact catalogue context.
                if (!page.snapshotComplete && page.items.isEmpty() &&
                    previous?.items?.isNotEmpty() == true && shownContextGeneration.value == generation
                ) {
                    loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.PARTIAL)
                    return@withLock
                }
                val replacement = ItemsPage(page.items.distinctBy { it.id }, page.continuation)
                if (!hasCurrentContext(generation)) return@withLock
                if (itemsPage.compareAndSet(previous, replacement)) {
                    shownContextGeneration.value = generation
                    title.value = page.title
                    consumedContinuations.clear()
                    acceptedPages = if (page.snapshotComplete) 1 else 0
                    acceptedRows = if (page.snapshotComplete) page.items.size.toLong() else 0L
                    loadState.value = when {
                        !page.snapshotComplete -> ArtistItemsLoadState(ArtistItemsLoadPhase.PARTIAL)
                        page.items.isEmpty() && page.continuation == null -> ArtistItemsLoadState(ArtistItemsLoadPhase.EMPTY)
                        page.continuation != null && acceptedPages >= maxPages -> ArtistItemsLoadState(ArtistItemsLoadPhase.LIMIT, initial = false)
                        else -> ArtistItemsLoadState(ArtistItemsLoadPhase.READY, initial = false)
                    }
                } else {
                    loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.READY, initial = false)
                }
            }
        }
    }

    fun loadMore() {
        val expected = loadState.value
        val generation = contextGeneration
        if (expected.phase != ArtistItemsLoadPhase.READY || !hasCurrentContext(generation)) return
        val continuation = itemsPage.value?.continuation ?: return
        viewModelScope.launch {
            loadContinuation(continuation, expected, generation)
        }
    }

    fun retry() {
        val expected = loadState.value
        if (!expected.canRetry) return
        if (expected.initial) loadInitial(expected, YouTube.artistCatalogContextGeneration.value)
        else {
            val generation = contextGeneration
            if (!hasCurrentContext(generation)) return
            val continuation = itemsPage.value?.continuation ?: return
            viewModelScope.launch { loadContinuation(continuation, expected, generation) }
        }
    }

    private suspend fun loadContinuation(continuation: String, expected: ArtistItemsLoadState, generation: Long) = continuationMutex.withLock {
        if (loadState.value !== expected || !hasCurrentContext(generation)) return@withLock
        val previous = itemsPage.value ?: return@withLock
        if (continuation != previous.continuation || continuation in consumedContinuations) return@withLock
        if (acceptedPages >= maxPages || sectionRequests >= 2 * maxPages) {
            loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.LIMIT, initial = false)
            return@withLock
        }
        sectionRequests++
        loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.LOADING_MORE, initial = false)
        val result = withTimeoutOrNull(ARTIST_ITEMS_REQUEST_TIMEOUT_MS) {
            YouTube.artistItemsContinuation(continuation, expectedArtistContext = generation)
        }
        currentCoroutineContext().ensureActive()
        if (!hasCurrentContext(generation)) return@withLock
        val page = result?.getOrNull()
        if (page == null) {
            loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.ERROR, initial = false)
            Log.w("ArtistItems", "Artist section request failed or timed out")
            return@withLock
        }
        val next = page.continuation
        if (!page.snapshotComplete || next != null &&
            (next.isBlank() || next == continuation || next in consumedContinuations)) {
            loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.PARTIAL, initial = false)
            Log.w("ArtistItems", "Incomplete or repeated artist section continuation")
            return@withLock
        }
        if (itemsPage.value !== previous) {
            loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.READY, initial = false)
            return@withLock
        }
        if (acceptedRows + page.items.size.toLong() > maxItems.toLong()) {
            loadState.value = ArtistItemsLoadState(ArtistItemsLoadPhase.LIMIT, initial = false)
            return@withLock
        }
        val replacement = ItemsPage((previous.items + page.items).distinctBy { it.id }, next)
        if (!hasCurrentContext(generation)) return@withLock
        if (itemsPage.compareAndSet(previous, replacement)) {
            consumedContinuations += continuation
            acceptedPages++
            acceptedRows += page.items.size
        }
        val empty = itemsPage.value?.items?.isEmpty() == true && itemsPage.value?.continuation == null
        val phase = when {
            empty -> ArtistItemsLoadPhase.EMPTY
            itemsPage.value?.continuation != null && acceptedPages >= maxPages -> ArtistItemsLoadPhase.LIMIT
            else -> ArtistItemsLoadPhase.READY
        }
        loadState.value = ArtistItemsLoadState(phase, initial = false)
    }
}
