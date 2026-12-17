package com.kalley.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo

data class TvInfo(val name: String, val host: String)

/** Busca TVs Android en el Wi-Fi (mDNS: _androidtvremote2._tcp). */
class Discovery(ctx: Context, private val onFound: (TvInfo) -> Unit) {
    private val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onStartDiscoveryFailed(t: String?, e: Int) {}
        override fun onStopDiscoveryFailed(t: String?, e: Int) {}
        override fun onDiscoveryStarted(t: String?) {}
        override fun onDiscoveryStopped(t: String?) {}
        override fun onServiceLost(i: NsdServiceInfo?) {}
        override fun onServiceFound(i: NsdServiceInfo) {
            synchronized(this@Discovery) { queue.add(i) }
            next()
        }
    }

    @Suppress("DEPRECATION")
    private fun next() {
        val i = synchronized(this) {
            if (resolving) null else queue.removeFirstOrNull()?.also { resolving = true }
        } ?: return
        try {
            nsd.resolveService(i, object : NsdManager.ResolveListener {
                override fun onResolveFailed(s: NsdServiceInfo?, e: Int) = done()
                override fun onServiceResolved(s: NsdServiceInfo) {
                    s.host?.hostAddress?.let { onFound(TvInfo(s.serviceName, it.substringBefore('%'))) }
                    done()
                }
            })
        } catch (_: Exception) { done() }
    }

    private fun done() {
        synchronized(this) { resolving = false }
        next()
    }

    fun start() {
        try { nsd.discoverServices("_androidtvremote2._tcp", NsdManager.PROTOCOL_DNS_SD, listener) } catch (_: Exception) {}
    }

    fun stop() {
        try { nsd.stopServiceDiscovery(listener) } catch (_: Exception) {}
    }
}
