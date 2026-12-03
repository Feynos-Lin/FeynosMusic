package com.feynos.music.jam

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.feynos.music.App
import com.feynos.music.MainActivity
import com.feynos.music.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps the jam connection alive while the phone is locked or the app is in the background.
 * Without this, Android cuts network access for background apps that aren't playing audio,
 * which dropped guests out of the jam (the music plays on the host, not on the guest phone).
 */
class JamService : Service() {
    companion object {
        private const val CHANNEL = "jam"
        private const val NOTIFICATION_ID = 4242
        private const val ACTION_LEAVE = "com.feynos.music.jam.LEAVE"

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, JamService::class.java)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, JamService::class.java)) }
        }
    }

    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CHANNEL, "Jam", NotificationManager.IMPORTANCE_LOW))
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(), type)

        // Keep Wi-Fi awake and the CPU able to receive messages from the host.
        runCatching {
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifiLock = getSystemService(WifiManager::class.java)?.createWifiLock(mode, "FeynosMusic:jam")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        runCatching {
            wakeLock = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FeynosMusic:jam")?.apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L) // safety cap: 6 hours
            }
        }

        val g = App.graph
        job = g.scope.launch(Dispatchers.Main) {
            combine(g.jam.state, g.player.state) { _, _ -> }.collect {
                runCatching { nm?.notify(NOTIFICATION_ID, build()) }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_LEAVE) App.graph.jam.leave()
        return START_NOT_STICKY
    }

    private fun build(): android.app.Notification {
        val g = App.graph
        val jam = g.jam.state.value
        val song = g.player.state.value.song
        val title = when (jam.role) {
            JamRole.HOST -> "Your jam is live · ${jam.members.size} ${if (jam.members.size == 1) "person" else "people"}"
            JamRole.GUEST -> "In ${jam.hostName.ifBlank { "a" }}'s jam"
            JamRole.NONE -> "Jam"
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val leave = PendingIntent.getService(
            this, 1, Intent(this, JamService::class.java).setAction(ACTION_LEAVE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(song?.let { "${it.title} · ${it.artist.orEmpty()}" } ?: "Connected")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, if (jam.role == JamRole.HOST) "End jam" else "Leave jam", leave)
            .build()
    }

    override fun onDestroy() {
        job?.cancel()
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        super.onDestroy()
    }
}
