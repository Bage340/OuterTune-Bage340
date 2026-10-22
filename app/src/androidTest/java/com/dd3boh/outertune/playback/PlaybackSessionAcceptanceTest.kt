package com.dd3boh.outertune.playback

import android.app.UiAutomation
import android.content.ComponentName
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class PlaybackSessionAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val arguments = InstrumentationRegistry.getArguments()
    private val previewPackage = "com.dd3boh.outertune.preview"
    private val controlTitle = "B3-Control-10"
    private lateinit var controlId: String
    private lateinit var controller: MediaController
    private lateinit var audioManager: AudioManager
    private lateinit var automation: UiAutomation
    private var focusRequest: AudioFocusRequest? = null
    private val lastFocusChange = AtomicInteger(0)

    @Before
    fun setUp() {
        val context = instrumentation.targetContext
        assumeTrue("Requires an explicitly owned Preview fixture", arguments.getString("ownedPlaybackFixture") == "return3-v1")
        assertEquals("com.dd3boh.outertune.preview.debug", context.packageName)
        automation = instrumentation.uiAutomation
        controlId = requireNotNull(arguments.getString("controlId"))
        val expectedHash = requireNotNull(arguments.getString("previewSha256"))
        require(Regex("[a-f0-9]{64}").matches(expectedHash))
        val info = context.packageManager.getApplicationInfo(previewPackage, 0)
        val digest = MessageDigest.getInstance("SHA-256")
        File(info.sourceDir).inputStream().use { stream ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        assertEquals(expectedHash, digest.digest().joinToString("") { "%02x".format(it) })
        audioManager = context.getSystemService(AudioManager::class.java)
        controller = connect()
        if (arguments.getString("allowEmptyColdPlayer") == "true" && onMain { controller.mediaItemCount == 0 }) {
            onMain {
                assertNull(controller.currentMediaItem)
                assertFalse(controller.playWhenReady)
                assertNull(controller.playerError)
            }
            compactControlBounds()
        } else owned { assertEquals(1, mediaItemCount) }
    }

    @After
    fun tearDown() {
        try {
            if (::controller.isInitialized) onMain {
                if (controller.currentMediaItem?.mediaId == controlId && controller.mediaMetadata.title?.toString() == controlTitle) {
                    controller.pause()
                }
            }
        } finally {
            try {
                focusRequest?.let { request -> onMain { audioManager.abandonAudioFocusRequest(request) } }
                focusRequest = null
            } finally {
                if (::controller.isInitialized) onMain { controller.release() }
            }
        }
    }

    @Test
    fun idleWithRetainedPlayIntentStartsFromVisiblePlayerButton() {
        startControl()
        owned { stop() }
        await("stop reaches IDLE") { playbackState == Player.STATE_IDLE }
        onMain { controller.release() }
        controller = connect()
        owned {
            assertEquals(Player.STATE_IDLE, playbackState)
            assertTrue(playWhenReady)
        }
        tapCompactPlayerToggle()
        await("visible button starts stopped player") { isPlaying && playbackState == Player.STATE_READY }
        val before = owned { currentPosition }
        SystemClock.sleep(1200)
        owned { pause() }
        await("position sample pauses") { !playWhenReady }
        assertTrue(owned { currentPosition } > before + 500)
    }

    @Test
    fun coldRestoredPausedControlStartsFromVisibleButton() {
        assumeTrue(arguments.getString("extendedPlaybackFixture") == "return4-v1")
        onMain { assertFalse(controller.playWhenReady) }
        tapCompactPlayerToggle()
        await("cold restored control starts from visible button") { isPlaying && playbackState == Player.STATE_READY }
        val before = owned { currentPosition }
        SystemClock.sleep(1200)
        owned { pause() }
        await("cold control pauses for actual position sample") { !playWhenReady }
        assertTrue(owned { currentPosition } > before + 500)
    }

    @Test
    fun rapidVisibleTogglesAndControllerReconnectCanResume() {
        assumeTrue(arguments.getString("extendedPlaybackFixture") == "return4-v1")
        startControl()
        repeat(8) {
            tapCompactPlayerToggle()
            SystemClock.sleep(100)
        }
        owned { pause() }
        await("rapid toggles settle paused") { !playWhenReady && !isPlaying }
        val paused = owned { currentPosition }
        SystemClock.sleep(800)
        assertTrue(kotlin.math.abs(owned { currentPosition } - paused) < 150)
        onMain { controller.release() }
        controller = connect()
        owned { assertFalse(playWhenReady) }
        tapCompactPlayerToggle()
        await("reconnected visible player resumes") { isPlaying && playbackState == Player.STATE_READY }
        val before = owned { currentPosition }
        SystemClock.sleep(1200)
        owned { pause() }
        await("reconnected control pauses for actual position sample") { !playWhenReady }
        assertTrue(owned { currentPosition } > before + 500)
    }

    @Test
    fun ownedShuffleCanBeEnabledBeforeSystemResumption() {
        assumeTrue(arguments.getString("extendedPlaybackFixture") == "return4-v1")
        startControl()
        owned { shuffleModeEnabled = true }
        await("owned shuffle enabled") { shuffleModeEnabled }
        owned { pause() }
        await("owned shuffled queue paused") { !playWhenReady }
    }

    @Test
    fun coldSystemPlaybackResumptionPreservesOwnedShuffleMode() {
        assumeTrue(arguments.getString("extendedPlaybackFixture") == "return4-v1")
        assumeTrue(arguments.getString("expectPersistedShuffle") == "true")
        onMain {
            assertEquals(0, controller.mediaItemCount)
            assertFalse(controller.playWhenReady)
            controller.play()
        }
        await("system playback resumption starts owned queue") { isPlaying && playbackState == Player.STATE_READY }
        owned { assertTrue("System playback resumption must retain the persisted shuffle mode", shuffleModeEnabled) }
    }

    @Test
    fun transientFocusLossResumesTheOwnedControlAfterFocusReturns() {
        assumeTrue("Focus policy must be enabled in Preview", arguments.getString("testAudioFocus") == "true")
        startControl()
        transientFocus {
            await("transient focus loss suppresses playback") {
                playWhenReady && !isPlaying && playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
            }
        }
        await("focus return resumes playback") { isPlaying && playWhenReady }
    }

    @Test
    fun manualPauseDuringTransientFocusLossPreventsAutomaticResume() {
        assumeTrue("Focus policy must be enabled in Preview", arguments.getString("testAudioFocus") == "true")
        startControl()
        transientFocus {
            await("transient focus loss arrives") { playWhenReady && !isPlaying }
            owned { pause() }
            await("manual pause clears play intent") { !playWhenReady }
        }
        SystemClock.sleep(1500)
        owned {
            assertFalse(playWhenReady)
            assertFalse(isPlaying)
            assertNull(playerError)
        }
    }

    private fun startControl() {
        owned {
            seekTo(0)
            prepare()
            play()
        }
        await("owned control starts") { isPlaying && playbackState == Player.STATE_READY }
    }

    private fun transientFocus(action: () -> Unit) {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener({ change -> lastFocusChange.set(change) }, Handler(Looper.getMainLooper()))
            .build()
        focusRequest = request
        assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, onMain { audioManager.requestAudioFocus(request) })
        try {
            action()
        } finally {
            onMain { audioManager.abandonAudioFocusRequest(request) }
            focusRequest = null
        }
    }

    private fun connect(): MediaController {
        val context = instrumentation.targetContext
        val token = SessionToken(context, ComponentName(previewPackage, MusicService::class.java.name))
        val future = onMain { MediaController.Builder(context, token).buildAsync() }
        return try {
            future.get(10, TimeUnit.SECONDS)
        } catch (error: Exception) {
            future.cancel(true)
            throw error
        }
    }

    private fun await(label: String, condition: MediaController.() -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (onMain { controller.mediaItemCount != 0 } && owned(condition)) return
            SystemClock.sleep(100)
        }
        val state = onMain { controller.run { "count=$mediaItemCount state=$playbackState intent=$playWhenReady playing=$isPlaying suppression=$playbackSuppressionReason" } }
        throw AssertionError("$label: $state focus=${lastFocusChange.get()}")
    }

    private fun <Value> owned(action: MediaController.() -> Value): Value = onMain {
        assertEquals(controlId, controller.currentMediaItem?.mediaId)
        assertEquals(controlTitle, controller.mediaMetadata.title?.toString())
        assertEquals(1, controller.mediaItemCount)
        assertNull(controller.playerError)
        controller.action()
    }

    private fun <Value> onMain(action: () -> Value): Value {
        val task = FutureTask(Callable { action() })
        instrumentation.runOnMainSync(task)
        return task.get()
    }

    private fun compactControlBounds(): Rect {
        val root = activeRoot()
        assertEquals(previewPackage, root.packageName?.toString())
        val window = Rect().also(root::getBoundsInScreen)
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        val titles = mutableListOf<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0
        while (pending.isNotEmpty()) {
            check(++visited <= 2048)
            val node = pending.removeFirst()
            val bounds = Rect().also(node::getBoundsInScreen)
            if (node.text?.toString() == controlTitle && !bounds.isEmpty) titles.add(node)
            for (index in 0 until node.childCount) node.getChild(index)?.let(pending::add)
        }
        assertTrue(titles.isNotEmpty())
        val title = titles.maxBy { node -> Rect().also(node::getBoundsInScreen).centerY() }
        var container = requireNotNull(title.parent)
        var ancestors = 0
        while (!container.isClickable) {
            check(++ancestors <= 6)
            container = requireNotNull(container.parent)
        }
        val row = Rect().also(container::getBoundsInScreen)
        assertTrue(row.centerY() > window.top + window.height() * .50)
        assertTrue(row.height() < window.height() * .40)
        pending.add(container)
        val controls = mutableListOf<Rect>()
        visited = 0
        while (pending.isNotEmpty()) {
            check(++visited <= 256)
            val node = pending.removeFirst()
            val bounds = Rect().also(node::getBoundsInScreen)
            if (node.className?.toString() == "android.widget.Button" && node.isClickable && node.isEnabled &&
                !bounds.isEmpty && row.contains(bounds)) controls.add(bounds)
            for (index in 0 until node.childCount) node.getChild(index)?.let(pending::add)
        }
        assertEquals(2, controls.size)
        return controls.minBy { it.centerX() }
    }

    private fun tapCompactPlayerToggle() {
        val target = compactControlBounds()
        val started = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(started, started, MotionEvent.ACTION_DOWN, target.centerX().toFloat(), target.centerY().toFloat(), 0)
        val up = MotionEvent.obtain(started, started + 60, MotionEvent.ACTION_UP, target.centerX().toFloat(), target.centerY().toFloat(), 0)
        try {
            assertTrue(automation.injectInputEvent(down, true))
            SystemClock.sleep(60)
            assertTrue(automation.injectInputEvent(up, true))
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun activeRoot(): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (SystemClock.elapsedRealtime() < deadline) {
            automation.rootInActiveWindow?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Active playback window unavailable")
    }
}
