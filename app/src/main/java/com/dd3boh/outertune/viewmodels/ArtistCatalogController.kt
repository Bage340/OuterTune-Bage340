package com.dd3boh.outertune.viewmodels

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal fun isLocalArtistCatalogId(id: String): Boolean = id.matches(Regex("LA[A-Za-z]{8}"))

internal fun isRemoteArtistCatalogId(id: String): Boolean =
    id.startsWith("UC") || id.startsWith("FEmusic_library_privately_owned_artist")

internal enum class ArtistCatalogChoice { AUTO, LIBRARY, ONLINE }
internal enum class ArtistCatalogMode { LIBRARY, ONLINE }

internal data class ArtistCatalogEnvironment(
    val artistRead: Boolean = false,
    val databaseArtistIsLocal: Boolean? = null,
    val hasLibraryContent: Boolean = false,
    val validatedNetwork: Boolean = false,
    val browseContextGeneration: Long? = null,
)

internal data class ArtistCatalogPresentation<T : Any>(
    val mode: ArtistCatalogMode = ArtistCatalogMode.LIBRARY,
    val page: T? = null,
    val pageContextGeneration: Long? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val remoteSupported: Boolean = false,
    val hasLibraryContent: Boolean = false,
    val validatedNetwork: Boolean = false,
)

/** One screen-confined owner for a single artist. Ownership, user choice and request differ. */
internal class ArtistCatalogController<T : Any>(
    private val artistId: String,
    private val scope: CoroutineScope,
    initialChoice: ArtistCatalogChoice,
    private val currentBrowseGeneration: () -> Long,
    private val load: suspend (String, Long) -> Result<T>,
    private val onFailure: (Throwable) -> Unit = {},
) {
    private val localId = isLocalArtistCatalogId(artistId)
    private val remoteId = isRemoteArtistCatalogId(artistId)
    private var environment = ArtistCatalogEnvironment()
    private var visible = false
    private var choice = initialChoice
    private var request: Job? = null
    private var generation = 0L
    private var attempted = false
    private var failed = false
    private var page: T? = null
    private var remoteGeneration: Long? = null

    private val mutablePresentation = MutableStateFlow(ArtistCatalogPresentation<T>())
    val presentation = mutablePresentation.asStateFlow()

    fun updateEnvironment(value: ArtistCatalogEnvironment) {
        environment = value
        refresh()
    }

    fun setVisible(value: Boolean) {
        if (visible == value) return
        visible = value
        refresh()
    }

    fun select(value: ArtistCatalogChoice) {
        choice = value
        refresh()
    }

    fun retry() {
        val current = currentBrowseGeneration()
        if (remoteGeneration != current) {
            refresh()
            return
        }
        if (admittedGeneration(current) == null || request != null || page != null || !failed) return
        attempted = false
        refresh()
    }

    /** Consult the live lease again for callbacks already composed for a prior page. */
    fun permitsRemoteAction(candidate: T): Boolean {
        val epoch = admittedGeneration(currentBrowseGeneration())
        return epoch != null && epoch == remoteGeneration && page === candidate
    }

    private fun supportsRemote(): Boolean =
        environment.artistRead && !localId && environment.databaseArtistIsLocal != true && remoteId

    private fun mode(expected: Long): ArtistCatalogMode =
        if (supportsRemote() && environment.validatedNetwork && choice != ArtistCatalogChoice.LIBRARY &&
            environment.browseContextGeneration == expected
        ) {
            ArtistCatalogMode.ONLINE
        } else {
            ArtistCatalogMode.LIBRARY
        }

    private fun admittedGeneration(current: Long): Long? =
        current.takeIf { visible && mode(it) == ArtistCatalogMode.ONLINE }

    private fun cancelRequest() {
        request?.let {
            generation++
            request = null
            it.cancel()
        }
    }

    private fun refresh() {
        val current = currentBrowseGeneration()
        if (remoteGeneration != current) {
            cancelRequest()
            remoteGeneration = current
            page = null
            attempted = false
            failed = false
        }
        val epoch = admittedGeneration(current)
        if (epoch == null) {
            cancelRequest()
            attempted = false
            failed = false
            present()
            return
        }
        if (!attempted && page == null) {
            attempted = true
            failed = false
            val ticket = ++generation
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    if (ticket != generation || admittedGeneration(currentBrowseGeneration()) != epoch) return@launch
                    val result = try {
                        load(artistId, epoch)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Result.failure(failure)
                    }
                    currentCoroutineContext().ensureActive()
                    if (ticket != generation || admittedGeneration(currentBrowseGeneration()) != epoch) return@launch
                    result.fold(
                        onSuccess = { page = it },
                        onFailure = {
                            if (it is CancellationException) {
                                attempted = false
                            } else {
                                failed = true
                                onFailure(it)
                            }
                        },
                    )
                } finally {
                    if (ticket == generation) {
                        request = null
                        // The authoritative flow can already be newer than the combined Room/route snapshot.
                        if (currentBrowseGeneration() != epoch) refresh() else present()
                    }
                }
            }
            request = job
            job.start()
        }
        present()
    }

    private fun present() {
        val current = currentBrowseGeneration()
        val active = admittedGeneration(current) != null && remoteGeneration == current
        val shownPage = page.takeIf { active }
        mutablePresentation.value = ArtistCatalogPresentation(
            mode = mode(current),
            page = shownPage,
            pageContextGeneration = current.takeIf { shownPage != null },
            loading = active && request != null,
            failed = active && failed,
            remoteSupported = supportsRemote(),
            hasLibraryContent = environment.hasLibraryContent,
            validatedNetwork = environment.validatedNetwork,
        )
    }
}
