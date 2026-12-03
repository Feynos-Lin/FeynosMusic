package com.feynos.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.widget.RemoteViews
import coil.imageLoader
import coil.request.ImageRequest
import com.feynos.music.App
import com.feynos.music.MainActivity
import com.feynos.music.R
import com.feynos.music.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Home-screen widget (wide). */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.render(context)
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        Widgets.handle(context, intent)
    }
}

/** Square widget for the Galaxy Z Flip cover screen (Flex Window); also works on the home screen. */
class CoverWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.render(context)
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        Widgets.handle(context, intent)
    }
}

object Widgets {
    private const val ACTION_TOGGLE = "com.feynos.music.widget.TOGGLE"
    private const val ACTION_NEXT = "com.feynos.music.widget.NEXT"
    private const val ACTION_PREV = "com.feynos.music.widget.PREV"

    @Volatile private var title = "Feynos Music"
    @Volatile private var artist = "Tap play to start listening"
    @Volatile private var playing = false
    @Volatile private var artUrl: String? = null
    @Volatile private var art: Bitmap? = null

    /** Called by the player whenever the song or play state changes. */
    fun update(context: Context, song: Song?, isPlaying: Boolean) {
        val app = context.applicationContext
        val changed = song?.title != title || song?.artist != artist || isPlaying != playing
        title = song?.title ?: "Feynos Music"
        artist = song?.artist ?: "Tap play to start listening"
        playing = isPlaying
        val url = song?.let { App.graph.artUrl(it.coverArt, it.albumId, 400) }
        if (url != artUrl) {
            artUrl = url
            art = null
            render(app)
            if (url != null) loadArt(app, url)
        } else if (changed) {
            render(app)
        }
    }

    private fun loadArt(context: Context, url: String) {
        App.graph.scope.launch(Dispatchers.IO) {
            val req = ImageRequest.Builder(context).data(url).size(400).allowHardware(false)
                .memoryCacheKey("widget:$url").build()
            val bmp = (context.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap ?: return@launch
            if (artUrl != url) return@launch
            // Keep the bitmap small: widgets have a size limit for images.
            art = if (bmp.width > 400 || bmp.height > 400) Bitmap.createScaledBitmap(bmp, 400, 400, true) else bmp
            render(context)
        }
    }

    fun handle(context: Context, intent: Intent) {
        val player = App.graph.player
        when (intent.action) {
            ACTION_TOGGLE -> player.toggle()
            ACTION_NEXT -> player.next()
            ACTION_PREV -> player.previous()
        }
    }

    private fun action(context: Context, cls: Class<*>, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, code, Intent(context, cls).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun build(context: Context, layout: Int, cls: Class<*>, base: Int): RemoteViews =
        RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.w_title, title)
            setTextViewText(R.id.w_artist, artist)
            setImageViewResource(R.id.w_play, if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
            val bmp = art
            if (bmp != null) setImageViewBitmap(R.id.w_art, bmp)
            else if (layout == R.layout.widget_player) setImageViewResource(R.id.w_art, R.drawable.ic_w_note)
            else setImageViewResource(R.id.w_art, android.R.color.transparent)
            setOnClickPendingIntent(R.id.w_play, action(context, cls, ACTION_TOGGLE, base + 1))
            setOnClickPendingIntent(R.id.w_next, action(context, cls, ACTION_NEXT, base + 2))
            setOnClickPendingIntent(R.id.w_prev, action(context, cls, ACTION_PREV, base + 3))
            val open = PendingIntent.getActivity(
                context, base, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            setOnClickPendingIntent(R.id.w_art, open)
            setOnClickPendingIntent(R.id.w_title, open)
        }

    fun render(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val home = mgr.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
        if (home.isNotEmpty()) mgr.updateAppWidget(home, build(context, R.layout.widget_player, PlayerWidget::class.java, 100))
        val cover = mgr.getAppWidgetIds(ComponentName(context, CoverWidget::class.java))
        if (cover.isNotEmpty()) mgr.updateAppWidget(cover, build(context, R.layout.widget_cover, CoverWidget::class.java, 200))
    }
}
