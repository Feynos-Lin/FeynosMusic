package com.feynos.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.feynos.music.data.Song
import com.feynos.music.player.VisualizerTap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.random.Random
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Visualizer styles, cycled with the visualizer button. */
val VisualizerStyles = listOf("off", "bars", "wave", "circle", "mirror", "orb", "galaxy", "tunnel", "aurora", "ridges")

fun visualizerLabel(style: String) = when (style) {
    "bars" -> "Bars"
    "wave" -> "Wave"
    "circle" -> "Circle"
    "mirror" -> "Mirror"
    "orb" -> "Orb"
    "galaxy" -> "Galaxy"
    "tunnel" -> "Tunnel"
    "aurora" -> "Aurora"
    "ridges" -> "Ridges"
    else -> "Off"
}

fun nextVisualizer(style: String): String = VisualizerStyles[(VisualizerStyles.indexOf(style) + 1) % VisualizerStyles.size]

/** A drop-down list of the visualizer styles. */
@Composable
fun VisualizerMenu(expanded: Boolean, onDismiss: () -> Unit) {
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        VisualizerStyles.forEach { style ->
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(visualizerLabel(style), fontWeight = if (style == settings.visualizer) FontWeight.Bold else null) },
                leadingIcon = if (style == settings.visualizer) ({ Icon(androidx.compose.material.icons.Icons.Rounded.Check, null) }) else null,
                onClick = {
                    scope.launch { graph.settings.update { it.copy(visualizer = style) } }
                    onDismiss()
                },
            )
        }
    }
}

/** Album art, or the visualizer in its place when one is switched on. */
@Composable
fun ArtOrVisualizer(song: Song, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape) {
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val style = settings.visualizer
    if (style == "off") {
        Cover(song.coverArt, albumId = song.albumId, modifier = modifier, size = 1000, shape = shape)
    } else {
        Box(
            modifier.clip(shape).background(Color.Black.copy(alpha = 0.25f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { FullVisualizer.open = true },
            contentAlignment = Alignment.Center,
        ) {
            if (style == "circle") {
                Cover(song.coverArt, albumId = song.albumId, modifier = Modifier.fillMaxSize(0.42f), size = 600, shape = CircleShape)
            }
            Visualizer(style, Modifier.fillMaxSize())
        }
    }
    if (FullVisualizer.open) FullScreenVisualizer(onClose = { FullVisualizer.open = false })
}

/** Whether the full-screen visualizer is showing. */
object FullVisualizer {
    var open by mutableStateOf(false)
}

/** The visualizer filling the screen. Tap to change style, the X or Back to close. */
@Composable
fun FullScreenVisualizer(onClose: () -> Unit) {
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val ps by graph.player.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val style = if (settings.visualizer == "off") "bars" else settings.visualizer
    var showInfo by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    LaunchedEffect(poke) {
        showInfo = true
        delay(4000)
        showInfo = false
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Hide the status and navigation bars while it's open.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val view = LocalView.current
        DisposableEffect(window) {
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                WindowInsetsControllerCompat(window, view).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
            onDispose { }
        }
        val song = ps.song
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    val next = nextVisualizer(style).let { if (it == "off") "bars" else it }
                    scope.launch { graph.settings.update { it.copy(visualizer = next) } }
                    graph.toast("Visualizer: ${visualizerLabel(next)}")
                    poke++
                },
            contentAlignment = Alignment.Center,
        ) {
            if (song != null) {
                Cover(song.coverArt, albumId = song.albumId, modifier = Modifier.fillMaxSize().blur(60.dp).alpha(0.35f), size = 600, shape = androidx.compose.ui.graphics.RectangleShape)
            }
            if (style == "circle") {
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val side = min(maxWidth.value, maxHeight.value).dp
                    if (song != null) Cover(song.coverArt, albumId = song.albumId, modifier = Modifier.size(side * 0.42f), size = 600, shape = CircleShape)
                    Visualizer(style, Modifier.size(side))
                }
            } else if (style == "bars" || style == "wave") {
                Visualizer(style, Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 96.dp))
            } else {
                Visualizer(style, Modifier.fillMaxSize())
            }
            if (showInfo) {
                IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) {
                    Icon(Icons.Rounded.Close, "Close", tint = Color.White)
                }
                if (song != null) {
                    Column(Modifier.align(Alignment.BottomStart).padding(24.dp)) {
                        Text(song.title, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist.orEmpty(), color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Tap to change style", color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun Visualizer(style: String, modifier: Modifier = Modifier) {
    val jam by graph.jam.state.collectAsStateWithLifecycle()
    // Keep the screen on and the audio tap running while this is showing.
    val view = LocalView.current
    DisposableEffect(Unit) {
        VisualizerTap.watchers++
        view.keepScreenOn = true
        onDispose {
            VisualizerTap.watchers--
            view.keepScreenOn = false
        }
    }
    if (jam.role == com.feynos.music.jam.JamRole.GUEST) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                "The visualizer follows music playing on this phone. In a jam the music plays on the host.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp),
            )
        }
        return
    }
    val frame by VisualizerTap.frames.collectAsStateWithLifecycle()
    val scene = remember { VisScene(VisualizerTap.BANDS) }
    var tick by remember { mutableLongStateOf(0L) }
    // Redraw every frame so everything keeps moving smoothly (also when paused).
    LaunchedEffect(Unit) { while (true) withFrameMillis { tick = it } }
    val accent = MaterialTheme.colorScheme.primary
    val accent2 = lerp(accent, Color.White, 0.55f)
    val hue = remember(accent) { FloatArray(3).also { android.graphics.Color.colorToHSV(accent.toArgb(), it) }[0] }
    Canvas(modifier) {
        val fresh = System.currentTimeMillis() - frame.at < 250
        scene.step(if (fresh) frame.bands else null, tick)
        val wave = if (fresh) frame.wave else FloatArray(frame.wave.size)
        when (style) {
            "bars" -> visBars(scene, accent, accent2)
            "wave" -> visWave(scene, wave, accent, accent2)
            "circle" -> visCircle(scene, accent, accent2)
            "mirror" -> visMirror(scene, hue)
            "orb" -> visOrb(scene, hue)
            "galaxy" -> visGalaxy(scene, hue)
            "tunnel" -> visTunnel(scene, hue)
            "aurora" -> visAurora(scene, hue)
            "ridges" -> visRidges(scene, accent)
        }
    }
}

/**
 * What the visualizers remember between frames: smoothed bands, beat detection, rotation,
 * and the stars, rings and past rows some styles draw. Same maths as the desktop and TV apps.
 */
class VisScene(val n: Int) {
    val shown = FloatArray(n)
    var t = 0f
    var dt = 1 / 60f
    private var lastMs = 0L
    var bass = 0f
    private var bassAvg = 0f
    private var lastBeat = -1f
    var beat = false
    var pulse = 0f
    var rot = 0f
    var level = 0f

    class Star(var a: Float, var d: Float, val s: Float, val hue: Float)
    class Ring(var age: Float, val shape: FloatArray, val spin: Float, val hue: Float)
    val stars = ArrayList<Star>()
    val rings = ArrayList<Ring>()
    var lastRing = 0f
    val history = ArrayDeque<FloatArray>()
    var lastHist = 0f

    fun step(target: FloatArray?, frameMs: Long) {
        dt = if (lastMs == 0L) 1 / 60f else ((frameMs - lastMs) / 1000f).coerceIn(0f, 0.1f)
        lastMs = frameMs
        t += dt
        for (i in 0 until n) {
            val v = target?.getOrNull(i) ?: 0f
            shown[i] = if (v > shown[i]) shown[i] + (v - shown[i]) * 0.6f else shown[i] - (shown[i] - v) * 0.12f
        }
        val nb = maxOf(1, n / 8)
        bass = (0 until nb).sumOf { (target?.getOrNull(it) ?: 0f).toDouble() }.toFloat() / nb
        bassAvg = bassAvg * 0.95f + bass * 0.05f
        level = shown.average().toFloat()
        beat = bass > bassAvg * 1.3f && bass > 0.25f && t - lastBeat > 0.28f
        if (beat) {
            lastBeat = t
            pulse = 1f
        }
        pulse *= exp(-dt * 4)
        rot += dt * (0.15f + level * 0.8f)
    }

    /** Band value with the bass in the middle and the treble at both ends (p from 0 to 1). */
    fun mirrored(p: Float, row: FloatArray = shown): Float {
        val d = abs(p - 0.5f) * 2
        return row[min(n - 1, (d * (n - 1)).toInt())]
    }
}

private fun hsl(h: Float, s: Float, l: Float, a: Float = 1f) =
    Color.hsl(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f), a.coerceIn(0f, 1f))

private fun androidx.compose.ui.graphics.drawscope.DrawScope.visBars(s: VisScene, accent: Color, accent2: Color) {
    val brush = Brush.verticalGradient(listOf(accent2, accent))
    val n = s.n
    val gap = size.width / n * 0.25f
    val w = size.width / n - gap
    for (i in 0 until n) {
        val h = (s.shown[i] * size.height * 0.9f).coerceAtLeast(3f)
        drawRoundRect(brush, topLeft = Offset(i * (w + gap) + gap / 2, size.height - h), size = Size(w, h), cornerRadius = CornerRadius(w / 2))
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.visWave(s: VisScene, wave: FloatArray, accent: Color, accent2: Color) {
    val path = Path()
    val mid = size.height / 2
    wave.forEachIndexed { i, v ->
        val x = size.width * i / (wave.size - 1)
        val y = mid - v * size.height * 0.45f * (0.6f + s.level)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, accent2.copy(alpha = 0.35f), style = Stroke(width = 14f))
    drawPath(path, accent, style = Stroke(width = 5f))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.visCircle(s: VisScene, accent: Color, accent2: Color) {
    val c = center
    val m = min(size.width, size.height)
    val r0 = m * 0.23f
    val maxLen = m * 0.25f
    val n = s.n * 2
    val brush = Brush.linearGradient(listOf(accent, accent2))
    for (i in 0 until n) {
        val v = s.shown[if (i < s.n) i else n - 1 - i]
        val a = (2 * PI * i / n - PI / 2).toFloat()
        val len = 4f + v * maxLen
        drawLine(brush, Offset(c.x + cos(a) * r0, c.y + sin(a) * r0), Offset(c.x + cos(a) * (r0 + len), c.y + sin(a) * (r0 + len)), strokeWidth = 7f, cap = StrokeCap.Round)
    }
}

/** Bars growing up and down from the middle, bass in the centre, in a sweep of colour. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.visMirror(s: VisScene, hue: Float) {
    val n = s.n * 2
    val bw = size.width / n
    val mid = size.height / 2
    for (i in 0 until n) {
        val p = (i + 0.5f) / n
        val v = s.mirrored(p)
        val d = abs(p - 0.5f) * 2
        val bh = maxOf(2f, v * size.height * 0.45f)
        val col = hsl(hue + d * 140, 0.85f, 0.6f + s.pulse * 0.15f)
        // A wider, faint bar behind gives a soft glow.
        drawRoundRect(col.copy(alpha = 0.25f), Offset(i * bw - bw * 0.1f, mid - bh - 4f), Size(bw * 1.2f, bh * 2 + 8f), CornerRadius(bw * 0.6f))
        drawRoundRect(col, Offset(i * bw + bw * 0.15f, mid - bh), Size(bw * 0.7f, bh * 2), CornerRadius(bw * 0.35f))
    }
}

/** Three soft shapes breathing with the music and turning against each other. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.visOrb(s: VisScene, hue: Float) {
    val c = center
    val m = min(size.width, size.height)
    val r0 = m * 0.24f * (1 + s.pulse * 0.08f)
    val n = s.n * 2
    for (k in 2 downTo 0) {
        val dir = if (k % 2 == 1) -1f else 1f
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) {
            val v = s.mirrored(i.toFloat() / n)
            val a = (2 * PI * i / n).toFloat() + s.rot * dir * (1 + k * 0.5f)
            val r = r0 * (1 - k * 0.12f) + v * m * 0.2f * (1 - k * 0.25f)
            xs[i] = c.x + cos(a) * r
            ys[i] = c.y + sin(a) * r
        }
        val path = Path()
        for (i in 0..n) {
            val j = i % n
            val q = (i + 1) % n
            val mx = (xs[j] + xs[q]) / 2
            val my = (ys[j] + ys[q]) / 2
            if (i == 0) path.moveTo(mx, my) else path.quadraticBezierTo(xs[j], ys[j], mx, my)
        }
        path.close()
        val hk = hue + k * 45
        drawPath(path, Brush.radialGradient(listOf(hsl(hk, 0.9f, 0.65f, 0.28f), hsl(hk, 0.9f, 0.45f, 0.04f)), c, r0 * 1.6f), blendMode = BlendMode.Plus)
        drawPath(path, hsl(hk, 0.95f, 0.6f, 0.3f), style = Stroke(width = (3 - k) * 6f), blendMode = BlendMode.Plus)
        drawPath(path, hsl(hk, 0.95f, 0.78f, 0.9f), style = Stroke(width = (3 - k) * 2.5f))
    }
}

/** Stars streaming out of the centre, faster on loud parts and bursting on the beat. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.visGalaxy(s: VisScene, hue: Float) {
    val c = center
    val m = max(size.width, size.height)
    val spawn = (2 + s.level * 10 + if (s.beat) 40 else 0) * s.dt * 60
    var i = 0
    while (i < spawn && s.stars.size < 500) {
        s.stars.add(VisScene.Star(Random.nextFloat() * 2 * PI.toFloat(), Random.nextFloat() * 0.02f, 0.12f + Random.nextFloat() * 0.3f, Random.nextFloat() * 70))
        i++
    }
    val speed = 0.5f + s.level * 3 + s.pulse * 3
    drawCircle(
        Brush.radialGradient(listOf(hsl(hue, 0.9f, 0.7f, 0.35f + s.pulse * 0.3f), hsl(hue, 0.9f, 0.5f, 0f)), c, m * 0.18f * (1 + s.bass)),
        radius = m * 0.18f * (1 + s.bass), center = c,
    )
    val it = s.stars.iterator()
    while (it.hasNext()) {
        val p = it.next()
        p.d += p.s * s.dt * speed * (0.3f + p.d * 2)
        p.a += s.dt * 0.35f * (1 - min(1f, p.d))
        if (p.d > 0.8f) {
            it.remove()
            continue
        }
        val r = (0.0015f + p.d * 0.006f) * m * (1 + s.pulse * 0.6f)
        drawCircle(hsl(hue + p.hue, 0.9f, 0.7f + p.d * 0.3f, min(1f, p.d * 5)), r, Offset(c.x + cos(p.a) * p.d * m, c.y + sin(p.a) * p.d * m), blendMode = BlendMode.Plus)
    }
}

/** Rings rushing towards you, each shaped by the sound at the moment it was sent. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.visTunnel(s: VisScene, hue: Float) {
    val c = center
    val m = hypot(size.width, size.height) / 2
    if (s.beat || s.t - s.lastRing > 0.15f) {
        s.lastRing = s.t
        s.rings.add(VisScene.Ring(0f, s.shown.copyOf(), s.rot, if (s.beat) 40f else 0f))
    }
    val n = s.n * 2
    val it = s.rings.iterator()
    while (it.hasNext()) {
        val r = it.next()
        r.age += s.dt * (1 + s.level * 1.5f)
        val big = m * 0.03f * exp(r.age * 2.2f)
        if (big > m * 1.1f) {
            it.remove()
            continue
        }
        val f = big / m
        val path = Path()
        for (i in 0..n) {
            val j = i % n
            val v = s.mirrored(j.toFloat() / n, r.shape)
            val a = (2 * PI * j / n).toFloat() + r.spin
            val rr = big * (1 + v * 0.35f)
            val x = c.x + cos(a) * rr
            val y = c.y + sin(a) * rr
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, hsl(hue + r.hue + f * 80, 0.9f, 0.65f, min(1f, f * 4) * (1.1f - f)), style = Stroke(width = 2f + f * 18f, join = StrokeJoin.Round))
    }
}

/** Layers of coloured light drifting like the northern lights, lifted by bass, mids and treble. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.visAurora(s: VisScene, hue: Float) {
    val w = size.width
    val h = size.height
    val layers = 4
    val per = s.n / layers
    val steps = 72
    for (k in 0 until layers) {
        var lv = 0f
        for (i in 0 until per) lv += s.shown[k * per + i]
        lv /= per
        val amp = h * (0.04f + lv * 0.2f + s.pulse * 0.03f)
        val base = h * (0.38f + k * 0.1f)
        val line = Path()
        val fill = Path()
        for (st in 0..steps) {
            val x = st.toFloat() / steps
            val y = base + sin(x * PI.toFloat() * 2 * (1 + k * 0.5f) + s.t * (0.6f + k * 0.3f)) * amp +
                sin(x * PI.toFloat() * 2 * 3.1f + s.t * 1.3f + k) * amp * 0.4f
            if (st == 0) { line.moveTo(0f, y); fill.moveTo(0f, y) } else { line.lineTo(w * x, y); fill.lineTo(w * x, y) }
        }
        fill.lineTo(w, h)
        fill.lineTo(0f, h)
        fill.close()
        val hk = hue + k * 35
        drawPath(fill, Brush.verticalGradient(listOf(hsl(hk, 0.9f, 0.65f, 0.4f), hsl(hk, 0.9f, 0.4f, 0f)), startY = base - amp, endY = base + h * 0.4f), blendMode = BlendMode.Plus)
        drawPath(line, hsl(hk, 1f, 0.8f, 0.85f), style = Stroke(width = 4f))
    }
}

/** Rows of past sound lined up like mountain ridges, newest at the front. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.visRidges(s: VisScene, accent: Color) {
    val w = size.width
    val h = size.height
    if (s.t - s.lastHist > 0.06f || s.history.isEmpty()) {
        s.lastHist = s.t
        s.history.addLast(s.shown.copyOf())
        if (s.history.size > 28) s.history.removeFirst()
    }
    val rows = 28
    val pts = 64
    s.history.forEachIndexed { j, row ->
        val depth = (j + rows - s.history.size).toFloat() / (rows - 1)
        val base = h * (0.14f + depth * 0.8f)
        val sx = 0.5f + depth * 0.5f
        val x0 = w * (1 - sx) / 2
        val span = w * sx
        val path = Path()
        path.moveTo(x0, base)
        for (p in 0..pts) {
            val q = p.toFloat() / pts
            val env = sin(q * PI.toFloat()).pow(1.5f)
            path.lineTo(x0 + span * q, base - s.mirrored(q, row) * h * 0.3f * sx * env)
        }
        path.lineTo(x0 + span, base)
        drawPath(path, Color(0xFF08080C))
        drawPath(path, (if (depth > 0.9f) Color.White else accent).copy(alpha = 0.25f + depth * 0.75f), style = Stroke(width = 3f, join = StrokeJoin.Round))
    }
}
