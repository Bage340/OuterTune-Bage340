package com.dd3boh.outertune.playback

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import com.dd3boh.outertune.constants.PersistentQueueKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.utils.dataStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.hilt.EntryPoints
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MediaResumptionEntryPoint {
    fun database(): MusicDatabase
}

/**
 * Blank cold sessions cannot promote a foreground player with no item. Consult the existing
 * persisted queue before calling Media3's handler. AsterTune GPL-3.0 reference 4b3c837676bb29ce582e5a7c0a1d1f6c2745ff29;
 * this app retains its existing Room queue selection/resumption and Media3 authorization.
 */
@UnstableApi
class ResumableMediaButtonReceiver : MediaButtonReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MEDIA_BUTTON || !intent.hasExtra(Intent.EXTRA_KEY_EVENT)) return
        val result = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                if (withinResumptionBudget {
                    if (app.dataStore.data.first()[PersistentQueueKey] == false) return@withinResumptionBudget false
                    withContext(Dispatchers.IO) {
                        EntryPoints.get(app, MediaResumptionEntryPoint::class.java).database().hasResumableQueue()
                    }
                }) handleIntentAndMaybeStartTheService(context, intent)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("MediaResumption", "Cold resumption unavailable: ${failure.javaClass.simpleName}")
            } finally {
                result.finish()
            }
        }
    }
}

internal suspend fun withinResumptionBudget(
    budgetMillis: Long = 1_500L,
    probe: suspend () -> Boolean,
): Boolean = withTimeoutOrNull(budgetMillis) { probe() } == true
