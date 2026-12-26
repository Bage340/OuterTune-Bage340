package com.dd3boh.outertune.ui.component

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalResources
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.playback.LocalQueuePlan
import com.dd3boh.outertune.playback.LocalQueueRejection
import com.dd3boh.outertune.playback.PlayerConnection
import com.dd3boh.outertune.playback.planLocalSongs
import com.dd3boh.outertune.playback.queues.ListQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private sealed interface LocalAction<out T> {
    data class Ready<T>(val contents: T) : LocalAction<T>
    data class Rejected(val reason: LocalQueueRejection) : LocalAction<Nothing>
}

/** Shared only by local media entry points. No provider, cache or download checks. */
class LocalQueueActions internal constructor(
    private val player: PlayerConnection,
    private val owner: Any,
    private val scope: CoroutineScope,
    private val snackbar: SnackbarHostState,
    private val text: (Int) -> String,
) {
    internal fun play(title: String, songs: List<Song>, selectedIndex: Int) {
        play(title, selectedIndex = selectedIndex) { songs }
    }

    internal fun play(
        title: String,
        shuffled: Boolean = false,
        selectedIndex: Int? = null,
        load: suspend () -> List<Song>,
    ) = checkFiles(selectedIndex, load, prepareAction = { it }) { selection ->
        player.playQueue(
            ListQueue(
                title = title,
                items = selection.items,
                startIndex = selection.startIndex,
                startShuffled = shuffled,
                protectSavedQueues = true,
            ),
        )
    }

    internal fun playLibraryMatch(title: String, songs: List<Song>, selectedIndex: Int, isCurrent: () -> Boolean) =
        checkFiles(selectedIndex, load = { songs }, prepareAction = { it }, isCurrent = isCurrent,
            includeCatalogEntries = true) { selection ->
            player.playQueue(ListQueue(title = title, items = selection.items, startIndex = selection.startIndex, protectSavedQueues = true))
        }

    internal fun playNext(load: suspend () -> List<Song>) = checkFiles(
        selectedIndex = null,
        load = load,
        prepareAction = { selection -> selection.items.map { it.toMediaItem() } },
        apply = { items -> player.enqueueNext(items) },
    )

    internal fun onlyIfReadable(song: Song, action: () -> Unit) =
        onlyIfReadableWhen(song, { true }, action)

    internal fun onlyIfReadableWhen(song: Song, isCurrent: () -> Boolean, action: () -> Unit) =
        checkFiles(selectedIndex = 0, load = { listOf(song) }, prepareAction = { Unit }, isCurrent = isCurrent) {
            action()
        }

    private fun <T> checkFiles(
        selectedIndex: Int?,
        load: suspend () -> List<Song>,
        prepareAction: (LocalQueuePlan.Ready) -> T,
        isCurrent: () -> Boolean = { true },
        includeCatalogEntries: Boolean = false,
        apply: (T) -> Unit,
    ) {
        if (!isCurrent()) return
        player.requestLocalQueue<LocalAction<T>>(owner, scope, prepare = {
            try {
                when (val plan = planLocalSongs(load(), selectedIndex, includeCatalogEntries)) {
                    is LocalQueuePlan.Ready -> LocalAction.Ready(prepareAction(plan))
                    is LocalQueuePlan.Rejected -> LocalAction.Rejected(plan.reason)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                LocalAction.Rejected(LocalQueueRejection.CHECK_FAILED)
            }
        }) { result ->
            if (!isCurrent()) return@requestLocalQueue
            when (result) {
                is LocalAction.Ready -> apply(result.contents)
                is LocalAction.Rejected -> {
                    val message = when (result.reason) {
                        LocalQueueRejection.SELECTED_FILE_UNAVAILABLE -> R.string.local_play_file_unavailable
                        LocalQueueRejection.NO_READABLE_FILES -> R.string.local_play_no_readable_files
                        LocalQueueRejection.CHECK_FAILED -> R.string.local_play_readiness_failed
                    }
                    scope.launch {
                        snackbar.showSnackbar(text(message), withDismissAction = true, duration = SnackbarDuration.Short)
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberLocalQueueActions(contextKey: Any?): LocalQueueActions? {
    val player = LocalPlayerConnection.current ?: return null
    val resources = LocalResources.current
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val owner = remember(player, contextKey) { Any() }
    DisposableEffect(player, owner) {
        onDispose { player.cancelLocalQueue(owner) }
    }
    return remember(player, owner, scope, snackbar, resources) {
        LocalQueueActions(player, owner, scope, snackbar) { resources.getString(it) }
    }
}
