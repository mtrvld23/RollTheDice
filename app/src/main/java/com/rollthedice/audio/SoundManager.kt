package com.rollthedice.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Roll and impact sounds. There are no asset files: short clips are synthesized at startup
 * (noise + decaying sine waves), written to cacheDir as WAV and loaded into [SoundPool].
 * The play* methods may be called from any thread.
 */
class SoundManager(context: Context) {

    @Volatile var enabled: Boolean = true

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(6)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private val loaded = HashSet<Int>()
    @Volatile private var throwId = 0
    @Volatile private var knockIds = IntArray(0)
    @Volatile private var released = false
    private val random = Random(System.nanoTime())

    /** Dedicated thread for play(): neither the GL thread nor the main thread waits for audio. */
    private val thread = HandlerThread("sfx", Process.THREAD_PRIORITY_AUDIO).apply { start() }
    private val handler = Handler(thread.looper)

    init {
        pool.setOnLoadCompleteListener { _, id, status ->
            if (status == 0) synchronized(loaded) { loaded += id }
        }
        val dir = File(context.cacheDir, "sfx").apply { mkdirs() }
        // Synthesis takes a fraction of a second, but keep it off the main thread.
        Thread({
            try {
                val t = load(File(dir, "throw_v2.wav"), Synth.whoosh(Random(11)))
                val k = IntArray(KNOCK_VARIANTS) { i -> load(File(dir, "knock_v2_$i.wav"), Synth.knock(Random(100 + i))) }
                if (!released) { throwId = t; knockIds = k }
            } catch (_: Exception) {
                // The app keeps working without sound.
            }
        }, "sfx-synth").start()
    }

    private fun load(file: File, samples: ShortArray): Int {
        if (!file.exists()) Wav.write(file, samples)
        return pool.load(file.path, 1)
    }

    private fun isReady(id: Int) = id != 0 && !released && synchronized(loaded) { id in loaded }

    fun playThrow() {
        val id = throwId
        if (!enabled || !isReady(id)) return
        val rate = 0.9f + random.nextFloat() * 0.1f
        handler.post { if (!released) pool.play(id, THROW_VOLUME, THROW_VOLUME, 1, 0, rate) }
    }

    /** @param strength normal impact speed (m/s in simulation units). */
    fun playImpact(strength: Float) {
        val ids = knockIds
        if (!enabled || ids.isEmpty()) return
        val id = ids[random.nextInt(ids.size)]
        if (!isReady(id)) return
        val v = ((strength - 2f) / 10f).coerceIn(0.08f, 1f) * KNOCK_VOLUME
        val rate = 0.9f + random.nextFloat() * 0.1f
        handler.post { if (!released) pool.play(id, v, v, 2, 0, rate) }
    }

    fun release() {
        released = true
        handler.removeCallbacksAndMessages(null)
        handler.post { pool.release() }
        thread.quitSafely()
    }

    private companion object {
        const val KNOCK_VARIANTS = 3
        const val THROW_VOLUME = 0.35f
        const val KNOCK_VOLUME = 0.8f
    }
}

/** Procedural clip synthesis (16-bit, mono, 44.1 kHz). */
internal object Synth {
    const val RATE = 44100

    /**
     * A die hitting a wooden table: a low, muted "thud" — a softened noise transient
     * through a low-pass filter, a 100–220 Hz fundamental and a quiet overtone below ~900 Hz.
     */
    fun knock(rnd: Random): ShortArray {
        val n = (RATE * (0.085f + rnd.nextFloat() * 0.015f)).toInt()
        val out = FloatArray(n)
        val fLow = 100f + rnd.nextFloat() * 120f
        val fMid = fLow * (2.3f + rnd.nextFloat() * 0.4f)
        val fHigh = 600f + rnd.nextFloat() * 300f
        var lp1 = 0f
        var lp2 = 0f
        val twoPi = 2f * PI.toFloat()
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            // Noise through a double low-pass (~1.5 kHz): a soft knock without a sharp click.
            val white = rnd.nextFloat() * 2f - 1f
            lp1 += 0.2f * (white - lp1)
            lp2 += 0.2f * (lp1 - lp2)
            val click = lp2 * exp(-t / 0.004f) * 1.6f
            val body = sin(twoPi * fLow * t) * exp(-t / 0.026f) * 0.85f
            val mid = sin(twoPi * fMid * t + 0.7f) * exp(-t / 0.012f) * 0.22f
            val ring = sin(twoPi * fHigh * t + 1.3f) * exp(-t / 0.006f) * 0.08f
            out[i] = click + body + mid + ring
        }
        fadeEdges(out, attack = 0.0015f)
        return normalize(out, 0.85f)
    }

    /** A quiet low "whoosh" on a roll: noise through a sweeping low-pass plus a dull rattle. */
    fun whoosh(rnd: Random): ShortArray {
        val n = (RATE * 0.22f).toInt()
        val out = FloatArray(n)
        var lp1 = 0f
        var lp2 = 0f
        var lp3 = 0f
        for (i in 0 until n) {
            val x = i.toFloat() / n
            // The filter cutoff sweeps up and down but stays low (~200–700 Hz).
            val cutoff = 0.025f + 0.07f * sin(PI.toFloat() * x)
            val white = rnd.nextFloat() * 2f - 1f
            lp1 += cutoff * (white - lp1)
            lp2 += cutoff * (lp1 - lp2)
            lp3 += cutoff * (lp2 - lp3)
            val env = sin(PI.toFloat() * x).let { it * it } * (1f - 0.4f * x)
            out[i] = lp3 * env * 4f
        }
        // A dull rattle, like a die shaken in a hand.
        repeat(3) {
            val start = (n * (0.1f + rnd.nextFloat() * 0.45f)).toInt()
            val f = 700f + rnd.nextFloat() * 500f
            val amp = 0.05f + rnd.nextFloat() * 0.05f
            val len = (RATE * 0.012f).toInt()
            for (j in 0 until len) {
                val i = start + j
                if (i >= n) break
                val t = j.toFloat() / RATE
                out[i] += sin(2f * PI.toFloat() * f * t) * exp(-t / 0.0025f) * amp
            }
        }
        fadeEdges(out, attack = 0.015f)
        return normalize(out, 0.6f)
    }
    private fun fadeEdges(buf: FloatArray, attack: Float) {
        val a = max(1, (RATE * attack).toInt())
        val r = max(1, (RATE * 0.004f).toInt())
        for (i in 0 until minOf(a, buf.size)) buf[i] *= i.toFloat() / a
        for (i in 0 until minOf(r, buf.size)) buf[buf.size - 1 - i] *= i.toFloat() / r
    }

    private fun normalize(buf: FloatArray, peak: Float): ShortArray {
        var m = 1e-6f
        for (v in buf) m = max(m, abs(v))
        val k = peak / m * Short.MAX_VALUE
        return ShortArray(buf.size) { (buf[it] * k).toInt().coerceIn(-32768, 32767).toShort() }
    }
}

/** Minimal WAV writer: 16-bit PCM, mono. */
internal object Wav {
    fun write(file: File, samples: ShortArray, rate: Int = Synth.RATE) {
        val dataSize = samples.size * 2
        val buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII)); buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII)); buf.putInt(16)
        buf.putShort(1) // PCM
        buf.putShort(1) // mono
        buf.putInt(rate); buf.putInt(rate * 2)
        buf.putShort(2); buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII)); buf.putInt(dataSize)
        for (s in samples) buf.putShort(s)
        val tmp = File(file.path + ".tmp")
        FileOutputStream(tmp).use { it.write(buf.array()) }
        tmp.renameTo(file)
    }
}
