package com.droid.lucidgravitywatch.util

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.core.net.toUri
import androidx.wear.remote.interactions.RemoteActivityHelper
import java.net.Inet4Address
import java.net.InetAddress

/**
 * The watch's Wi-Fi address, from Android. A watch is on Bluetooth to its phone most of the
 * time with Wi-Fi off: asking for a Wi-Fi network brings it up, and it stays up until [release].
 *
 * Only the log page uses the network asked for here. The app's own requests to Lucid Cloud go on
 * whichever way the watch chooses for them, as before.
 */
class AndroidWifiAddressSource(
    private val context: Context,
    private val waitMs: Int = WIFI_WAIT_MS
) : WifiAddressSource {
    private var held: ConnectivityManager.NetworkCallback? = null

    @Synchronized
    override fun request(onResult: (InetAddress?) -> Unit) {
        release()
        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (manager == null) {
            onResult(null)
            return
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var told: InetAddress? = null

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                // The address a phone on the same Wi-Fi can type: the one in the old, short form.
                val address = linkProperties.linkAddresses
                    .map { it.address }
                    .firstOrNull { it is Inet4Address && !it.isLoopbackAddress } ?: return
                if (address == told) return
                told = address
                onResult(address)
            }

            override fun onLost(network: Network) {
                told = null
                onResult(null)
            }

            override fun onUnavailable() = onResult(null)
        }
        try {
            val wifi = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            manager.requestNetwork(wifi, callback, waitMs)
            held = callback
        } catch (_: RuntimeException) {
            // Not allowed, or too many requests held: the same to the wearer as no Wi-Fi.
            onResult(null)
        }
    }

    @Synchronized
    override fun release() {
        val callback = held ?: return
        held = null
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
        }
    }

    private companion object {
        /** A watch's Wi-Fi takes its time to come up. */
        const val WIFI_WAIT_MS = 20_000
    }
}

/**
 * Opens an address on the paired phone, the way "open on phone" does for a web page. The phone
 * decides what opens it: for a "mailto:" address, its mail app.
 */
class WearPhoneLinkOpener(private val context: Context) : PhoneLinkOpener {
    override fun open(uri: String, onDone: (Boolean) -> Unit) {
        try {
            val view = Intent(Intent.ACTION_VIEW)
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setData(uri.toUri())
            val asked = RemoteActivityHelper(context).startRemoteActivity(view)
            asked.addListener({ onDone(runCatching { asked.get() }.isSuccess) }, { it.run() })
        } catch (_: RuntimeException) {
            // No phone service on this watch.
            onDone(false)
        }
    }
}
