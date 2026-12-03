package com.feynos.music.jam

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Jam over the local Wi-Fi network: the host runs a small TCP server advertised with
 * Bonjour / NSD ("_feynosjam._tcp"), guests find it and connect. Messages are the same
 * JSON as the Bluetooth (Nearby) transport, one per line. This is how the Apple TV
 * talks to phones. All callbacks are delivered on the main thread.
 */
class WifiJam(
    context: Context,
    private val onConnected: (id: String) -> Unit,
    private val onMessage: (id: String, line: String) -> Unit,
    private val onDisconnected: (id: String) -> Unit,
) {
    companion object {
        const val SERVICE_TYPE = "_feynosjam._tcp."
        const val PREFIX = "wifi:"
    }

    private val app = context.applicationContext
    private val nsd = app.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool()
    private val counter = AtomicInteger(0)

    private class Peer(val socket: Socket, val writer: BufferedWriter)

    private val peers = ConcurrentHashMap<String, Peer>()
    private val services = ConcurrentHashMap<String, NsdServiceInfo>()
    private var server: ServerSocket? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var multicast: WifiManager.MulticastLock? = null

    // ---------------- Host ----------------

    fun host(name: String, onError: (String) -> Unit) {
        try {
            val s = ServerSocket(0)
            server = s
            io.execute {
                while (!s.isClosed) {
                    val socket = try { s.accept() } catch (e: Exception) { break }
                    attach("$PREFIX${counter.incrementAndGet()}", socket, announce = true)
                }
            }
            val info = NsdServiceInfo().apply {
                serviceName = name
                serviceType = SERVICE_TYPE
                port = s.localPort
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) {}
                override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                    main.post { onError("Wi-Fi jam unavailable (code $errorCode)") }
                }
                override fun onServiceUnregistered(info: NsdServiceInfo) {}
                override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            }
            registration = listener
            nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            onError("Wi-Fi jam unavailable: ${e.message}")
        }
    }

    // ---------------- Guest ----------------

    fun discover(onFound: (id: String, name: String) -> Unit, onLost: (id: String) -> Unit) {
        stopDiscovery()
        runCatching {
            multicast = app.getSystemService(WifiManager::class.java)?.createMulticastLock("feynos-jam")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceType.contains("_feynosjam")) return
                val id = PREFIX + info.serviceName
                services[id] = info
                main.post { onFound(id, info.serviceName) }
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                val id = PREFIX + info.serviceName
                services.remove(id)
                main.post { onLost(id) }
            }
        }
        discovery = listener
        runCatching { nsd?.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun stopDiscovery() {
        discovery?.let { d -> runCatching { nsd?.stopServiceDiscovery(d) } }
        discovery = null
        runCatching { multicast?.release() }
        multicast = null
    }

    @Suppress("DEPRECATION")
    fun connect(id: String, onResult: (ok: Boolean, error: String?) -> Unit) {
        val info = services[id] ?: return onResult(false, "That jam is no longer available")
        nsd?.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                main.post { onResult(false, "Couldn't reach that jam (code $errorCode)") }
            }

            override fun onServiceResolved(resolved: NsdServiceInfo) {
                io.execute {
                    try {
                        val socket = Socket()
                        socket.connect(InetSocketAddress(resolved.host, resolved.port), 8000)
                        attach(id, socket, announce = false)
                        main.post { onResult(true, null) }
                    } catch (e: Exception) {
                        main.post { onResult(false, "Couldn't connect: ${e.message}") }
                    }
                }
            }
        }) ?: onResult(false, "Wi-Fi discovery isn't available on this phone")
    }

    // ---------------- Both ----------------

    private fun attach(id: String, socket: Socket, announce: Boolean) {
        socket.tcpNoDelay = true
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        peers[id] = Peer(socket, writer)
        if (announce) main.post { onConnected(id) }
        io.execute {
            try {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isNotBlank()) main.post { onMessage(id, line) }
                }
            } catch (_: Exception) {
            }
            if (peers.remove(id) != null) main.post { onDisconnected(id) }
            runCatching { socket.close() }
        }
    }

    fun isWifi(id: String) = id.startsWith(PREFIX)

    fun send(id: String, line: String) {
        val p = peers[id] ?: return
        io.execute {
            try {
                synchronized(p) {
                    p.writer.write(line)
                    p.writer.write("\n")
                    p.writer.flush()
                }
            } catch (_: Exception) {
                runCatching { p.socket.close() }
            }
        }
    }

    fun disconnect(id: String) {
        peers.remove(id)?.let { p -> runCatching { p.socket.close() } }
    }

    fun stopAll() {
        stopDiscovery()
        registration?.let { r -> runCatching { nsd?.unregisterService(r) } }
        registration = null
        runCatching { server?.close() }
        server = null
        peers.keys.toList().forEach { disconnect(it) }
        services.clear()
    }
}
