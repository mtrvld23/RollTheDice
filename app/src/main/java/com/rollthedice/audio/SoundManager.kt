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
 * Roll, impact and history sounds. There are no asset files: short clips are synthesized at startup
 * (noise + decaying sine waves), written to cacheDir as WAV and loaded into [SoundPool].
 * The play* methods may be called from any thread.
 */
class SoundManager(context: Context) {

    @Volatile var enabled: Boolean = true

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(10)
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
    @Volatile private var landIds = IntArray(0)
    @Volatile private var placeIds = IntArray(0)
    @Volatile private var dropId = 0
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
                val files = HashSet<String>()
                fun clip(name: String, samples: () -> ShortArray): Int { files += name; return load(File(dir, name), samples) }
                val t = clip("throw_v3.wav") { Synth.whoosh(Random(11)) }
                val k = IntArray(KNOCK_VARIANTS) { i -> clip("clink_v5_$i.wav") { Synth.clink(Random(100 + i)) } }
                val l = IntArray(LAND_VARIANTS) { i -> clip("land_v5_$i.wav") { Synth.land(Random(300 + i)) } }
                val p = IntArray(PLACE_VARIANTS) { i -> clip("place_v4_$i.wav") { Synth.place(Random(200 + i)) } }
                val d = clip("theme_v2.wav") { Synth.themeTap(Random(500)) }
                // Clips of earlier versions are no longer used.
                dir.listFiles()?.forEach { if (it.name !in files) it.delete() }
                if (!released) { throwId = t; knockIds = k; landIds = l; placeIds = p; dropId = d }
            } catch (_: Exception) {
                // The app keeps working without sound.
            }
        }, "sfx-synth").start()
    }

    private fun load(file: File, samples: () -> ShortArray): Int {
        if (!file.exists()) Wav.write(file, samples())
        return pool.load(file.path, 1)
    }

    private fun isReady(id: Int) = id != 0 && !released && synchronized(loaded) { id in loaded }

    fun playThrow() {
        val id = throwId
        if (!enabled || !isReady(id)) return
        val rate = 0.84f + random.nextFloat() * 0.08f
        handler.post { if (!released) pool.play(id, THROW_VOLUME, THROW_VOLUME, 1, 0, rate) }
    }

    /**
     * @param strength normal impact speed (m/s in simulation units).
     * @param withDie a die striking another die (a muted clink); otherwise a die landing on the
     *   table or bumping a wall (a soft, velvety thud).
     */
    fun playImpact(strength: Float, withDie: Boolean) {
        val ids = if (withDie) knockIds else landIds
        if (!enabled || ids.isEmpty()) return
        val id = ids[random.nextInt(ids.size)]
        if (!isReady(id)) return
        val v = ((strength - 2f) / 10f).coerceIn(0.08f, 1f) * (if (withDie) KNOCK_VOLUME else LAND_VOLUME)
        val rate = 0.92f + random.nextFloat() * 0.16f
        handler.post { if (!released) pool.play(id, v, v, 2, 0, rate) }
    }

    /**
     * A dull tap as a result lands in the history: the same single tap for a die or a set.
     * @param preview play it even while sound is off (the switch that turns sound on plays it).
     */
    fun playPlace(preview: Boolean = false) {
        val ids = placeIds
        if ((!enabled && !preview) || ids.isEmpty()) return
        val id = ids[random.nextInt(ids.size)]
        if (!isReady(id)) return
        val rate = 0.95f + random.nextFloat() * 0.1f
        handler.postDelayed({ if (!released) pool.play(id, PLACE_VOLUME, PLACE_VOLUME, 1, 0, rate) }, PLACE_DELAY_MS)
    }
    /** A soft, high tap with a faint room reverb as a new theme spreads over the screen. */
    fun playDrop() {
        val id = dropId
        if (!enabled || !isReady(id)) return
        val rate = 0.96f + random.nextFloat() * 0.08f
        handler.post { if (!released) pool.play(id, DROP_VOLUME, DROP_VOLUME, 1, 0, rate) }
    }

    fun release() {
        released = true
        handler.removeCallbacksAndMessages(null)
        handler.post { pool.release() }
        thread.quitSafely()
    }

    private companion object {
        const val KNOCK_VARIANTS = 5
        const val LAND_VARIANTS = 5
        const val PLACE_VARIANTS = 4
        const val PLACE_DELAY_MS = 40L
        const val THROW_VOLUME = 0.35f
        const val KNOCK_VOLUME = 0.26f
        const val LAND_VOLUME = 0.55f
        const val PLACE_VOLUME = 0.5f
        const val DROP_VOLUME = 0.24f
    }
}

/** Procedural clip synthesis (16-bit, mono, 44.1 kHz). */
internal object Synth {
    const val RATE = 44100

    /**
     * A die striking another die: a small, muted clink — a low-passed tick with a dull ~1.2 kHz
     * partial and a woody ~550 Hz knock, all gone within a couple of milliseconds, so nothing rings.
     */
    fun clink(rnd: Random): ShortArray {
        val n = (RATE * 0.025f).toInt()
        val out = FloatArray(n)
        val twoPi = 2f * PI.toFloat()
        val f1 = 1050f + rnd.nextFloat() * 350f
        val fWood = 480f + rnd.nextFloat() * 140f
        val p1 = rnd.nextFloat() * twoPi
        var lp1 = 0f
        var lp2 = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val white = rnd.nextFloat() * 2f - 1f
            lp1 += 0.18f * (white - lp1)
            lp2 += 0.18f * (lp1 - lp2)
            out[i] = lp2 * exp(-t / 0.0012f) * 1.8f +
                sin(twoPi * f1 * t + p1) * exp(-t / 0.0018f) * 0.3f +
                sin(twoPi * fWood * t) * exp(-t / 0.003f) * 0.45f
        }
        fadeEdges(out, attack = 0.0006f)
        return normalize(out, 0.7f)
    }

    /**
     * A die landing on the table, as on a thin pile over wood: like the history tap but softer and
     * more velvety — heavily low-passed noise with a slow attack over a short ~250 Hz and ~95 Hz body.
     */
    fun land(rnd: Random): ShortArray {
        val n = (RATE * 0.04f).toInt()
        val out = FloatArray(n)
        val twoPi = 2f * PI.toFloat()
        val fTap = 220f + rnd.nextFloat() * 70f
        val fThump = 85f + rnd.nextFloat() * 25f
        var lp1 = 0f
        var lp2 = 0f
        var lp3 = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val white = rnd.nextFloat() * 2f - 1f
            // A third filter stage takes off the remaining edge: the "pile" over the wood.
            lp1 += 0.05f * (white - lp1)
            lp2 += 0.05f * (lp1 - lp2)
            lp3 += 0.05f * (lp2 - lp3)
            val brush = lp3 * exp(-t / 0.004f) * 3.2f
            val tap = sin(twoPi * fTap * t) * exp(-t / 0.005f) * 0.4f
            val thump = sin(twoPi * fThump * t) * exp(-t / 0.009f) * 0.6f
            out[i] = brush + tap + thump
        }
        fadeEdges(out, attack = 0.0035f)
        return normalize(out, 0.7f)
    }
    /**
     * A result put into the history: a short, dull, low tap with nothing ringing after it —
     * a muffled ~400 Hz knock over a brief ~120 Hz thump, both gone within a few milliseconds.
     */
    fun place(rnd: Random): ShortArray {
        val n = (RATE * 0.035f).toInt()
        val out = FloatArray(n)
        val twoPi = 2f * PI.toFloat()
        val fTap = 360f + rnd.nextFloat() * 120f
        val fThump = 110f + rnd.nextFloat() * 30f
        var lp1 = 0f
        var lp2 = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val white = rnd.nextFloat() * 2f - 1f
            lp1 += 0.06f * (white - lp1)
            lp2 += 0.06f * (lp1 - lp2)
            val noise = lp2 * exp(-t / 0.002f) * 2.2f
            val tap = sin(twoPi * fTap * t) * exp(-t / 0.004f) * 0.45f
            val thump = sin(twoPi * fThump * t) * exp(-t / 0.008f) * 0.7f
            out[i] = noise + tap + thump
        }
        fadeEdges(out, attack = 0.0015f)
        return normalize(out, 0.75f)
    }
    /**
     * A new theme applied: a soft, high tap like the history's ([place], pitched up), dying away in a
     * faint room reverb — a smooth tail of dull diffuse noise (no repeats of the tap) over some 0.4 s.
     */
    fun themeTap(rnd: Random): ShortArray {
        val tap = (RATE * 0.03f).toInt()
        val n = (RATE * 0.45f).toInt()
        val dry = FloatArray(tap)
        val twoPi = 2f * PI.toFloat()
        val fTap = 600f + rnd.nextFloat() * 50f
        val fThump = 180f + rnd.nextFloat() * 20f
        var lp1 = 0f
        var lp2 = 0f
        for (i in 0 until tap) {
            val t = i.toFloat() / RATE
            val white = rnd.nextFloat() * 2f - 1f
            lp1 += 0.07f * (white - lp1)
            lp2 += 0.07f * (lp1 - lp2)
            val noise = lp2 * exp(-t / 0.0015f) * 1.6f
            val knock = sin(twoPi * fTap * t) * exp(-t / 0.004f) * 0.45f
            val thump = sin(twoPi * fThump * t) * exp(-t / 0.006f) * 0.5f
            dry[i] = noise + knock + thump
        }
        fadeEdges(dry, attack = 0.003f)
        // The room: the tap smeared by a dense, decaying noise response that swells in over a few
        // milliseconds (no distinct echo) and gets duller as it fades.
        val irLen = n - tap
        val ir = FloatArray(irLen)
        var lp = 0f
        for (i in 0 until irLen) {
            val t = i.toFloat() / RATE
            val white = rnd.nextFloat() * 2f - 1f
            lp += (0.25f * exp(-t / 0.15f) + 0.04f) * (white - lp)
            val swell = 1f - exp(-t / 0.012f)
            ir[i] = lp * swell * exp(-t / 0.11f)
        }
        val wet = FloatArray(n)
        for (i in 0 until tap) {
            val d = dry[i]
            if (d == 0f) continue
            for (j in 0 until irLen step 1) {
                val k = i + j
                if (k >= n) break
                wet[k] += d * ir[j]
            }
        }
        var wetPeak = 1e-6f
        for (v in wet) wetPeak = max(wetPeak, abs(v))
        var dryPeak = 1e-6f
        for (v in dry) dryPeak = max(dryPeak, abs(v))
        val out = FloatArray(n)
        for (i in 0 until n) out[i] = (if (i < tap) dry[i] else 0f) + wet[i] / wetPeak * dryPeak * 0.16f
        fadeEdges(out, attack = 0.003f)
        return normalize(out, 0.6f)
    }
    /**
     * Water spreading over a surface: a soft, low wash of filtered noise that swells and ebbs over
     * some 0.6 s (its filter opening and closing like a wave), with a few faint, tiny bubbles in it.
     */
    fun spill(rnd: Random): ShortArray {
        val n = (RATE * 0.62f).toInt()
        val out = FloatArray(n)
        val twoPi = 2f * PI.toFloat()
        var lp1 = 0f
        var lp2 = 0f
        var hp = 0f
        var prev = 0f
        for (i in 0 until n) {
            val x = i.toFloat() / n
            // Rises quickly, then ebbs away slowly.
            val env = (1f - exp(-x * 14f)) * exp(-x * 4.2f)
            val cutoff = 0.02f + 0.07f * env
            val white = rnd.nextFloat() * 2f - 1f
            lp1 += cutoff * (white - lp1)
            lp2 += cutoff * (lp1 - lp2)
            // A gentle high-pass takes off the rumble, so it sounds wet rather than windy.
            hp = 0.985f * (hp + lp2 - prev)
            prev = lp2
            out[i] = hp * env * 7f
        }
        // Tiny bubbles: short soft blips whose pitch rises, scattered over the wash.
        repeat(7) {
            val start = (n * (0.05f + rnd.nextFloat() * 0.55f)).toInt()
            val f0 = 700f + rnd.nextFloat() * 900f
            val amp = 0.05f + rnd.nextFloat() * 0.06f
            val len = (RATE * (0.012f + rnd.nextFloat() * 0.012f)).toInt()
            var phase = 0f
            for (j in 0 until len) {
                val k = start + j
                if (k >= n) break
                val t = j.toFloat() / RATE
                phase += twoPi * f0 * (1f + 6f * t) / RATE
                val e = sin(PI.toFloat() * j / len)
                out[k] += sin(phase) * e * e * amp
            }
        }
        fadeEdges(out, attack = 0.02f)
        return normalize(out, 0.55f)
    }

    /**
     * A light water drop: a soft sine whose pitch rises quickly (~500 Hz to ~1.3 kHz, the "plip" of a
     * drop) and fades within some 60 ms, over a faint low body.
     */
    fun drop(): ShortArray {
        val n = (RATE * 0.09f).toInt()
        val out = FloatArray(n)
        val twoPi = 2f * PI.toFloat()
        var phase = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val f = 500f + 800f * (1f - exp(-t / 0.012f))
            phase += twoPi * f / RATE
            val plip = sin(phase) * exp(-t / 0.022f)
            val body = sin(twoPi * 180f * t) * exp(-t / 0.01f) * 0.25f
            out[i] = plip + body
        }
        fadeEdges(out, attack = 0.002f)
        return normalize(out, 0.6f)
    }

    /** A short, low "whoosh" on a roll: noise through a sweeping low-pass plus a faint rattle. */
    fun whoosh(rnd: Random): ShortArray {
        val n = (RATE * 0.13f).toInt()
        val out = FloatArray(n)
        var lp1 = 0f
        var lp2 = 0f
        var lp3 = 0f
        for (i in 0 until n) {
            val x = i.toFloat() / n
            // The filter cutoff sweeps up and down and stays very low (~90–350 Hz).
            val cutoff = 0.013f + 0.035f * sin(PI.toFloat() * x)
            val white = rnd.nextFloat() * 2f - 1f
            lp1 += cutoff * (white - lp1)
            lp2 += cutoff * (lp1 - lp2)
            lp3 += cutoff * (lp2 - lp3)
            val env = sin(PI.toFloat() * x).let { it * it } * (1f - 0.5f * x)
            out[i] = lp3 * env * 6f
        }
        // A faint, dull rattle, like dice shaken in a hand.
        repeat(2) {
            val start = (n * (0.15f + rnd.nextFloat() * 0.4f)).toInt()
            val f = 380f + rnd.nextFloat() * 260f
            val amp = 0.04f + rnd.nextFloat() * 0.04f
            val len = (RATE * 0.012f).toInt()
            for (j in 0 until len) {
                val i = start + j
                if (i >= n) break
                val t = j.toFloat() / RATE
                out[i] += sin(2f * PI.toFloat() * f * t) * exp(-t / 0.0025f) * amp
            }
        }
        fadeEdges(out, attack = 0.01f)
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
