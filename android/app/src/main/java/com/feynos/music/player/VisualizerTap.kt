package com.feynos.music.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/** One frame for the visualizer: frequency bands (0..1) and a short waveform (-1..1). */
class VisFrame(val bands: FloatArray, val wave: FloatArray, val at: Long)

/**
 * Reads the decoded audio on its way to the speaker (no microphone permission needed)
 * and turns it into bands and a waveform. Only does work while a visualizer is on screen.
 */
@OptIn(UnstableApi::class)
object VisualizerTap : TeeAudioProcessor.AudioBufferSink {
    const val BANDS = 48
    private const val N = 1024
    private val ring = FloatArray(N)
    private var pos = 0
    private var sampleRate = 44100
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private var last = 0L
    @Volatile var watchers = 0

    private val _frames = MutableStateFlow(VisFrame(FloatArray(BANDS), FloatArray(128), 0L))
    val frames: StateFlow<VisFrame> = _frames

    private val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / (N - 1))).toFloat() }
    private val re = FloatArray(N)
    private val im = FloatArray(N)

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        sampleRate = sampleRateHz
        channels = channelCount.coerceAtLeast(1)
        this.encoding = encoding
        pos = 0
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (watchers <= 0) return
        val b = buffer.duplicate().order(ByteOrder.nativeOrder())
        when (encoding) {
            C.ENCODING_PCM_FLOAT -> {
                val fb = b.asFloatBuffer()
                while (fb.remaining() >= channels) {
                    var sum = 0f
                    repeat(channels) { sum += fb.get() }
                    push(sum / channels)
                }
            }
            C.ENCODING_PCM_16BIT -> {
                val sb = b.asShortBuffer()
                while (sb.remaining() >= channels) {
                    var sum = 0f
                    repeat(channels) { sum += sb.get() / 32768f }
                    push(sum / channels)
                }
            }
            else -> return
        }
        val now = System.currentTimeMillis()
        if (now - last >= 30) {
            last = now
            analyse(now)
        }
    }

    private fun push(v: Float) {
        ring[pos] = v
        pos = (pos + 1) % N
    }

    private fun analyse(now: Long) {
        for (i in 0 until N) {
            re[i] = ring[(pos + i) % N] * window[i]
            im[i] = 0f
        }
        fft(re, im)
        val bands = FloatArray(BANDS)
        val lo = 40.0
        val hi = (sampleRate / 2.0).coerceAtMost(16000.0)
        for (b in 0 until BANDS) {
            val f0 = lo * (hi / lo).pow(b.toDouble() / BANDS)
            val f1 = lo * (hi / lo).pow((b + 1).toDouble() / BANDS)
            val i0 = (f0 / sampleRate * N).toInt().coerceIn(1, N / 2 - 1)
            val i1 = (f1 / sampleRate * N).toInt().coerceIn(i0 + 1, N / 2)
            var peak = 0.0
            for (i in i0 until i1) peak = maxOf(peak, hypot(re[i].toDouble(), im[i].toDouble()))
            val db = 20 * log10(peak / (N / 4) + 1e-9)
            bands[b] = ((db + 60) / 60).toFloat().coerceIn(0f, 1f)
        }
        val wave = FloatArray(128) { ring[(pos + N - 256 + it * 2) % N] }
        _frames.value = VisFrame(bands, wave, now)
    }

    private fun fft(x: FloatArray, y: FloatArray) {
        val n = x.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tx = x[i]; x[i] = x[j]; x[j] = tx
                val ty = y[i]; y[i] = y[j]; y[j] = ty
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until len / 2) {
                    val ur = x[i + k]; val ui = y[i + k]
                    val vr = x[i + k + len / 2] * cr - y[i + k + len / 2] * ci
                    val vi = x[i + k + len / 2] * ci + y[i + k + len / 2] * cr
                    x[i + k] = ur + vr; y[i + k] = ui + vi
                    x[i + k + len / 2] = ur - vr; y[i + k + len / 2] = ui - vi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
