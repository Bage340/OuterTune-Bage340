// https://github.com/FoedusProgramme/Gramophone/blob/94baf6aca52ce7ca97715325853cbda555e55ca7/app/src/main/java/org/akanework/gramophone/ui/MediaControllerViewModel.kt
package com.dd3boh.outertune.playback

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.media3.common.Player
import androidx.media3.common.util.Log
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.dd3boh.outertune.App
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException

class MediaControllerViewModel(application: Application) : AndroidViewModel(application),
    DefaultLifecycleObserver, MediaBrowser.Listener {

    private val context: App
        get() = getApplication()
    /** Main-looper ownership: a disconnect/completion belongs only to its own attachment. */
    private class Attachment(
        val host: LifecycleHost,
        val future: ListenableFuture<MediaBrowser>,
        var browser: MediaBrowser? = null,
    )

    private var attachment: Attachment? = null
    private val customCommandListenersImpl = LifecycleCallbackListImpl<
                (MediaController, SessionCommand, Bundle) -> ListenableFuture<SessionResult>>()
    private val connectionListenersImpl =
        LifecycleCallbackListImpl<LifecycleCallbackListImpl.Disposable.(MediaBrowser, Lifecycle) -> Unit>()
    val customCommandListeners
        get() = customCommandListenersImpl.toBaseInterface()
    val connectionListeners
        get() = connectionListenersImpl.toBaseInterface()

    override fun onStart(owner: LifecycleOwner) {
        attachment?.let { retire(it, release = true) }
        val host = LifecycleHost()
        val sessionToken = SessionToken(context, ComponentName(context, MusicService::class.java))
        val future = MediaBrowser.Builder(context, sessionToken)
            .setListener(this)
            .buildAsync()
        val next = Attachment(host, future)
        attachment = next
        // Install identity before adding the completion listener; stale completion is already
        // handled by releaseFuture on retirement and must never publish another UI owner.
        future.addListener({
            if (attachment !== next) return@addListener
            val browser = try {
                future.get()
            } catch (_: CancellationException) {
                retire(next, release = false)
                return@addListener
            } catch (_: ExecutionException) {
                // A failed/rejected connection stays detached, without logging response details.
                retire(next, release = false)
                Log.w("MediaControllerOwner", "Controller connection failed or was rejected")
                return@addListener
            }
            if (!browser.isConnected) {
                retire(next, release = true)
                return@addListener
            }
            next.browser = browser
            host.lifecycleRegistry.currentState = Lifecycle.State.CREATED
            if (attachment === next) {
                connectionListenersImpl.dispatch { it(browser, host.lifecycle) }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun retire(expected: Attachment, release: Boolean) {
        if (attachment !== expected) return
        // Clear ownership first so synchronous/reentrant onDisconnected cannot erase a newer
        // controller. Destroy UI observers while the old service is still available.
        attachment = null
        expected.browser = null
        try {
            expected.host.destroy()
        } finally {
            if (release) MediaController.releaseFuture(expected.future)
        }
    }

    fun addControllerCallback(
        lifecycle: Lifecycle?,
        callback: LifecycleCallbackListImpl.Disposable.(MediaBrowser, Lifecycle) -> Unit
    ) {
        // TODO migrate this to kt flows or LiveData?
        val current = attachment
        val instance = current?.browser?.takeIf { it.isConnected }
        var skip = false
        if (instance != null && current != null) {
            val ds = LifecycleCallbackListImpl.DisposableImpl()
            ds.callback(instance, current.host.lifecycle)
            skip = ds.disposed
        }
        if (instance == null || !skip) {
            connectionListeners.addCallback(lifecycle, callback)
        }
    }

    fun addRecreationalPlayerListener(lifecycle: Lifecycle, callback: (Player) -> Player.Listener) {
        addControllerCallback(lifecycle) { controller, controllerLifecycle ->
            controller.registerLifecycleCallback(
                LifecycleIntersection(lifecycle, controllerLifecycle).lifecycle,
                callback(controller)
            )
        }
    }

    fun get(): MediaBrowser? = attachment?.browser?.takeIf { it.isConnected }

    override fun onDisconnected(controller: MediaController) {
        val current = attachment ?: return
        // A callback can precede the posted future listener. Inspect only this completed
        // future, never an old controller or a pending one.
        val known = current.browser ?: current.future.takeIf { it.isDone && !it.isCancelled }
            ?.let { runCatching { it.get() }.getOrNull() }
        if (known === controller) retire(current, release = false)
    }

    override fun onStop(owner: LifecycleOwner) {
        attachment?.let { retire(it, release = true) }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        attachment?.let { retire(it, release = true) }
        customCommandListenersImpl.release()
        connectionListenersImpl.release()
    }

    override fun onCleared() {
        attachment?.let { retire(it, release = true) }
        customCommandListenersImpl.release()
        connectionListenersImpl.release()
        super.onCleared()
    }

    override fun onCustomCommand(
        controller: MediaController,
        command: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        var future: ListenableFuture<SessionResult>? = null
        val listenerIterator = customCommandListenersImpl.iterator()
        while (listenerIterator.hasNext() && (future == null || (future.isDone &&
                    future.get().resultCode == SessionResult.RESULT_ERROR_NOT_SUPPORTED))
        ) {
            future = listenerIterator.next()(controller, command, args)
        }
        return future ?: super.onCustomCommand(controller, command, args)
    }

    fun getService(): MusicService? {
        val mediaBrowser = get() ?: return null
        mediaBrowser.sendCustomCommand(
            SessionCommand(MusicService.COMMAND_GET_BINDER, Bundle.EMPTY),
            Bundle.EMPTY
        ).get().extras.run {
            return (getBinder("music_binder") as MusicService.MusicBinder).service
        }
    }

    private class LifecycleHost : LifecycleOwner {
        val lifecycleRegistry = LifecycleRegistry(this)
        override val lifecycle
            get() = lifecycleRegistry

        fun destroy() {
            // you cannot set DESTROYED before setting CREATED
            // this would leak observers if the LifecycleHost is exposed to clients before ON_CREATE
            // but it's not and that is apparently what google wanted to achieve with this check
            if (lifecycle.currentState != Lifecycle.State.INITIALIZED)
                lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
    }

    class LifecycleIntersection(
        private val lifecycleOne: Lifecycle,
        private val lifecycleTwo: Lifecycle
    ) : LifecycleOwner, LifecycleEventObserver {
        private val lifecycleRegistry = LifecycleRegistry(this)
        override val lifecycle
            get() = lifecycleRegistry

        init {
            lifecycleRegistry.addObserver(object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    lifecycleOne.removeObserver(this@LifecycleIntersection)
                    lifecycleTwo.removeObserver(this@LifecycleIntersection)
                }
            })
            lifecycleOne.addObserver(this)
            lifecycleTwo.addObserver(this)
        }

        override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
            if (lifecycleOne.currentState == Lifecycle.State.DESTROYED ||
                lifecycleTwo.currentState == Lifecycle.State.DESTROYED
            ) {
                // you cannot set DESTROYED before setting CREATED
                if (lifecycle.currentState == Lifecycle.State.INITIALIZED)
                    lifecycleRegistry.currentState = Lifecycle.State.CREATED
                lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
                return
            }
            val target = lifecycleOne.currentState.coerceAtMost(lifecycleTwo.currentState)
            if (target == lifecycleRegistry.currentState) return
            lifecycleRegistry.currentState = target
        }
    }
}

fun Player.registerLifecycleCallback(lifecycle: Lifecycle, callback: Player.Listener) {
    addListener(callback)
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) {
            removeListener(callback)
        }
    })
}
