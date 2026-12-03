package com.feynos.music.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AppSettings(
    val serverUrl: String = "",
    val username: String = "",
    val token: String = "",
    val salt: String = "",
    val lbToken: String = "",
    val lbUser: String = "",
    val scrobbleNavidrome: Boolean = true,
    val scrobbleLb: Boolean = true,
    val wifiBitrate: Int = 0,
    val mobileBitrate: Int = 192,
    val format: String = "raw",
    val downloadOriginal: Boolean = true,
    val syncMixes: Boolean = false,
    val dynamicColor: Boolean = false,
    val autoUpdate: Boolean = true,
    val cacheMb: Int = 1024,
    val lastMixGen: Long = 0,
    val autoCovers: Boolean = true,
    val theme: String = "feynos",
    val layout: String = "feynos",
    val visualizer: String = "off",
    /** ListenBrainz through the account linked on the Navidrome server: only the user name is kept, Navidrome sends the listens. */
    val lbViaServer: Boolean = false,
    /** Whether this Navidrome account had ListenBrainz linked when signing in. */
    val serverLbLinked: Boolean = false,
) {
    val loggedIn: Boolean get() = serverUrl.isNotBlank() && username.isNotBlank() && token.isNotBlank()
    val lbConnected: Boolean get() = lbUser.isNotBlank() && (lbToken.isNotBlank() || lbViaServer)
}

class SettingsStore(private val context: Context) {
    private val kServer = stringPreferencesKey("server")
    private val kUser = stringPreferencesKey("user")
    private val kToken = stringPreferencesKey("token")
    private val kSalt = stringPreferencesKey("salt")
    private val kLbToken = stringPreferencesKey("lb_token")
    private val kLbUser = stringPreferencesKey("lb_user")
    private val kScrobbleNd = booleanPreferencesKey("scrobble_nd")
    private val kScrobbleLb = booleanPreferencesKey("scrobble_lb")
    private val kWifi = intPreferencesKey("wifi_bitrate")
    private val kMobile = intPreferencesKey("mobile_bitrate")
    private val kFormat = stringPreferencesKey("format")
    private val kDlOriginal = booleanPreferencesKey("dl_original")
    private val kSyncMixes = booleanPreferencesKey("sync_mixes")
    private val kDynamic = booleanPreferencesKey("dynamic_color")
    private val kAutoUpdate = booleanPreferencesKey("auto_update")
    private val kCache = intPreferencesKey("cache_mb")
    private val kLastMix = longPreferencesKey("last_mix")
    private val kAutoCovers = booleanPreferencesKey("auto_covers")
    private val kTheme = stringPreferencesKey("theme")
    private val kLayout = stringPreferencesKey("layout")
    private val kVisualizer = stringPreferencesKey("visualizer")
    private val kLbViaServer = booleanPreferencesKey("lb_via_server")
    private val kServerLb = booleanPreferencesKey("server_lb_linked")

    private val _state = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current: AppSettings get() = _state.value

    fun init(scope: CoroutineScope) {
        _state.value = runBlocking { read(context.dataStore.data.first()) }
        scope.launch { context.dataStore.data.collect { _state.value = read(it) } }
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        val prefs = context.dataStore.edit { p -> write(p, transform(read(p))) }
        _state.value = read(prefs)
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            serverUrl = p[kServer] ?: d.serverUrl,
            username = p[kUser] ?: d.username,
            token = p[kToken] ?: d.token,
            salt = p[kSalt] ?: d.salt,
            lbToken = p[kLbToken] ?: d.lbToken,
            lbUser = p[kLbUser] ?: d.lbUser,
            scrobbleNavidrome = p[kScrobbleNd] ?: d.scrobbleNavidrome,
            scrobbleLb = p[kScrobbleLb] ?: d.scrobbleLb,
            wifiBitrate = p[kWifi] ?: d.wifiBitrate,
            mobileBitrate = p[kMobile] ?: d.mobileBitrate,
            format = p[kFormat] ?: d.format,
            downloadOriginal = p[kDlOriginal] ?: d.downloadOriginal,
            syncMixes = p[kSyncMixes] ?: d.syncMixes,
            dynamicColor = p[kDynamic] ?: d.dynamicColor,
            autoUpdate = p[kAutoUpdate] ?: d.autoUpdate,
            cacheMb = p[kCache] ?: d.cacheMb,
            lastMixGen = p[kLastMix] ?: d.lastMixGen,
            autoCovers = p[kAutoCovers] ?: d.autoCovers,
            theme = p[kTheme] ?: d.theme,
            layout = p[kLayout] ?: d.layout,
            visualizer = p[kVisualizer] ?: d.visualizer,
            lbViaServer = p[kLbViaServer] ?: d.lbViaServer,
            serverLbLinked = p[kServerLb] ?: d.serverLbLinked,
        )
    }

    private fun write(p: MutablePreferences, s: AppSettings) {
        p[kServer] = s.serverUrl
        p[kUser] = s.username
        p[kToken] = s.token
        p[kSalt] = s.salt
        p[kLbToken] = s.lbToken
        p[kLbUser] = s.lbUser
        p[kScrobbleNd] = s.scrobbleNavidrome
        p[kScrobbleLb] = s.scrobbleLb
        p[kWifi] = s.wifiBitrate
        p[kMobile] = s.mobileBitrate
        p[kFormat] = s.format
        p[kDlOriginal] = s.downloadOriginal
        p[kSyncMixes] = s.syncMixes
        p[kDynamic] = s.dynamicColor
        p[kAutoUpdate] = s.autoUpdate
        p[kCache] = s.cacheMb
        p[kLastMix] = s.lastMixGen
        p[kTheme] = s.theme
        p[kLayout] = s.layout
        p[kVisualizer] = s.visualizer
        p[kLbViaServer] = s.lbViaServer
        p[kServerLb] = s.serverLbLinked
        p[kAutoCovers] = s.autoCovers
    }
}
