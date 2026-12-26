package com.dd3boh.outertune.utils

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], manifest = Config.NONE)
class NetworkConnectivityObserverTest {
    private fun capabilities(validated: Boolean): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also {
            shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (validated) shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    @Test fun reportsInitiallyDisconnectedWithoutWaitingForACallback() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        shadowOf(manager).clearAllNetworks()
        val observer = NetworkConnectivityObserver(context)
        val statuses = mutableListOf<Boolean>()
        val collector = launch(Dispatchers.Unconfined) { observer.networkStatus.collect { statuses += it } }
        try {
            assertEquals(listOf(false), statuses)
        } finally {
            collector.cancel()
            observer.unregister()
        }
    }

    @Test fun losingOldNetworkAfterHandoverDoesNotStopTheNewConnection() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadow = shadowOf(manager)
        shadow.clearAllNetworks()
        val observer = NetworkConnectivityObserver(context)
        val statuses = mutableListOf<Boolean>()
        val collector = launch(Dispatchers.Unconfined) { observer.networkStatus.collect { statuses += it } }
        val callback = shadow.networkCallbacks.single()
        val wifi = ShadowNetwork.newInstance(101)
        val cellular = ShadowNetwork.newInstance(102)
        val internet = capabilities(validated = true)
        try {
            callback.onAvailable(wifi)
            callback.onCapabilitiesChanged(wifi, internet)
            callback.onAvailable(cellular)
            callback.onCapabilitiesChanged(cellular, internet)
            callback.onLost(wifi)
            assertEquals(true, statuses.last())
            callback.onLost(cellular)
            assertEquals(false, statuses.last())
        } finally {
            collector.cancel()
            observer.unregister()
        }
    }

    @Test fun internetCapableVpnIsUsableWithoutSystemValidation() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadow = shadowOf(manager)
        shadow.clearAllNetworks()
        val observer = NetworkConnectivityObserver(context)
        val statuses = mutableListOf<Boolean>()
        val collector = launch(Dispatchers.Unconfined) { observer.networkStatus.collect { statuses += it } }
        val callback = shadow.networkCallbacks.single()
        val network = ShadowNetwork.newInstance(103)
        try {
            callback.onAvailable(network)
            callback.onCapabilitiesChanged(network, capabilities(validated = false))
            assertEquals(true, statuses.last())
            callback.onCapabilitiesChanged(network, capabilities(validated = true))
            assertEquals(true, statuses.last())
        } finally {
            collector.cancel()
            observer.unregister()
        }
    }
}
