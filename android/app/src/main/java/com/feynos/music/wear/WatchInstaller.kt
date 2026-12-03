package com.feynos.music.wear

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.feynos.music.BuildConfig
import com.feynos.music.Graph
import com.feynos.music.util.AppJson
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.File

/** A watch found on the Wi-Fi with wireless debugging on. */
data class FoundService(val name: String, val host: String, val port: Int)

/**
 * Installs and updates the Feynos Music watch app straight from the phone, the way a computer
 * would with adb: over the watch's Wi-Fi "wireless debugging", paired once with a 6-digit code.
 */
class WatchInstaller(private val ctx: Context, private val graph: Graph) {
    private val dir = File(ctx.filesDir, "adb").apply { mkdirs() }
    private val keyFile = File(dir, "adbkey.pem")
    private val certFile = File(dir, "adbkey.crt")
    private val prefs = ctx.getSharedPreferences("watch_install", Context.MODE_PRIVATE)

    private val _pairing = MutableStateFlow<List<FoundService>>(emptyList())
    /** Watches currently showing the "Pair new device" code. */
    val pairing: StateFlow<List<FoundService>> = _pairing.asStateFlow()
    private val _connect = MutableStateFlow<List<FoundService>>(emptyList())
    /** Watches with wireless debugging on, ready to install to. */
    val connect: StateFlow<List<FoundService>> = _connect.asStateFlow()

    var paired: Boolean
        get() = prefs.getBoolean("paired", false)
        private set(v) = prefs.edit().putBoolean("paired", v).apply()
    var lastHost: String
        get() = prefs.getString("host", "").orEmpty()
        set(v) = prefs.edit().putString("host", v).apply()

    /** Loads this phone's adb key (made once and kept, so pairing is only needed the first time). */
    @Synchronized
    private fun ensureKey() {
        if (keyFile.exists() && certFile.exists()) {
            try {
                KadbCert.set(certFile.readBytes(), keyFile.readBytes())
                return
            } catch (e: Exception) {
                // Expired or damaged: make a new one (the watch will need pairing again).
                paired = false
            }
        }
        val (cert, key) = KadbCert.get(
            cn = "Feynos Music", ou = "Phone", o = "Feynos", l = "Home", st = "Home", c = "US",
            notAfter = System.currentTimeMillis() + 10L * 365 * 24 * 3600 * 1000,
        )
        certFile.writeBytes(cert)
        keyFile.writeBytes(key)
    }

    suspend fun pair(host: String, port: Int, code: String) = withContext(Dispatchers.IO) {
        ensureKey()
        Kadb.pair(host, port, code.trim(), "Feynos Music on ${Build.MODEL}")
        paired = true
        lastHost = host
    }

    /** The version of the watch app installed on the watch, or null if it isn't installed. */
    suspend fun installedVersion(host: String, port: Int): String? = withContext(Dispatchers.IO) {
        ensureKey()
        Kadb.create(host, port, connectTimeout = 10_000, socketTimeout = 30_000).use { k ->
            val out = k.shell("dumpsys package com.feynos.music | grep versionName").allOutput
            Regex("""versionName=(\S+)""").find(out)?.groupValues?.get(1)
        }
    }

    data class Release(val version: String, val url: String, val name: String)

    /** The newest watch app on the GitHub releases page. */
    suspend fun latestRelease(): Release? = withContext(Dispatchers.IO) {
        val repo = BuildConfig.GITHUB_REPO.ifBlank { "Feynos-Lin/FeynosMusic" }
        val req = Request.Builder().url("https://api.github.com/repos/$repo/releases?per_page=50")
            .header("Accept", "application/vnd.github+json").build()
        val arr = graph.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw Exception("GitHub returned HTTP ${r.code}")
            AppJson.parseToJsonElement(r.body?.string().orEmpty()) as? JsonArray
        } ?: return@withContext null
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val tag = o["tag_name"]?.jsonPrimitive?.content ?: continue
            if (!tag.startsWith("wear-v")) continue
            val asset = (o["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?.firstOrNull { it["name"]?.jsonPrimitive?.content?.endsWith(".apk") == true } ?: continue
            return@withContext Release(
                tag.removePrefix("wear-v"),
                asset["browser_download_url"]!!.jsonPrimitive.content,
                asset["name"]!!.jsonPrimitive.content,
            )
        }
        null
    }

    /** Downloads the newest watch app and installs it on the watch. */
    suspend fun install(host: String, port: Int, status: (String) -> Unit): String = withContext(Dispatchers.IO) {
        ensureKey()
        status("Finding the newest watch app…")
        val rel = latestRelease() ?: throw Exception("No watch app found on the releases page")
        status("Downloading ${rel.name}…")
        val file = File(ctx.cacheDir, "watch.apk")
        graph.http.newCall(Request.Builder().url(rel.url).build()).execute().use { r ->
            if (!r.isSuccessful) throw Exception("Download failed (HTTP ${r.code})")
            file.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
        }
        status("Installing on the watch… (this can take a minute)")
        Kadb.create(host, port, connectTimeout = 15_000, socketTimeout = 180_000).use { k ->
            k.install(file, "-r")
        }
        file.delete()
        lastHost = host
        rel.version
    }

    // ---------- Finding the watch on the network ----------

    private val nsd by lazy { ctx.getSystemService(Context.NSD_SERVICE) as NsdManager }
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()

    /** Looks for watches with wireless debugging on (and ones showing a pairing code). */
    fun startDiscovery() {
        stopDiscovery()
        discover("_adb-tls-pairing._tcp", _pairing)
        discover("_adb-tls-connect._tcp", _connect)
    }

    fun stopDiscovery() {
        listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
        listeners.clear()
        _pairing.value = emptyList()
        _connect.value = emptyList()
    }

    private fun discover(type: String, into: MutableStateFlow<List<FoundService>>) {
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceLost(info: NsdServiceInfo) {
                into.update { list -> list.filterNot { it.name == info.serviceName } }
            }
            @Suppress("DEPRECATION")
            override fun onServiceFound(info: NsdServiceInfo) {
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        val host = i.host?.hostAddress ?: return
                        if (host.contains(':')) return // skip IPv6
                        val found = FoundService(i.serviceName, host, i.port)
                        into.update { list -> list.filterNot { it.name == found.name } + found }
                    }
                })
            }
        }
        runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) }.onSuccess { listeners += l }
    }
}
