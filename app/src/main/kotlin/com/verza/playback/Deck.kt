package com.verza.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A value over a song's own time (seconds): before the first piece its first value, between pieces the
 * last one's end, each piece straight (`LIN`), by a constant ratio (`EXP`, for frequencies), or along the
 * equal-power curve in (`IN`, sine) or out (`OUT`, cosine), as the computer's crossfades are.
 */
class Curve(private val pieces: List<Piece>) {
    enum class Shape { LIN, EXP, IN, OUT }
    class Piece(val t0: Double, val t1: Double, val v0: Double, val v1: Double, val shape: Shape = Shape.LIN)

    private var at = 0

    fun value(t: Double): Double {
        if (pieces.isEmpty()) return 0.0
        if (at >= pieces.size || t < pieces[at].t0) at = 0
        while (at + 1 < pieces.size && t >= pieces[at + 1].t0) at++
        val p = pieces[at]
        if (t < p.t0) return if (at == 0) p.v0 else pieces[at - 1].v1
        if (t >= p.t1) return p.v1
        val x = (t - p.t0) / (p.t1 - p.t0)
        return when (p.shape) {
            Shape.LIN -> p.v0 + (p.v1 - p.v0) * x
            Shape.EXP -> p.v0 * (p.v1 / p.v0).pow(x)
            Shape.IN -> p.v0 + (p.v1 - p.v0) * sin(x * PI / 2)
            Shape.OUT -> p.v1 + (p.v0 - p.v1) * cos(x * PI / 2)
        }
    }

    companion object {
        fun flat(v: Double) = Curve(listOf(Piece(0.0, 0.0, v, v)))
    }
}

/**
 * All a mix does to one deck, in its song's own time (seconds): its volume, the bass shelf (gain and
 * corner), the highpass a roll sweeps with, what goes into the echo and the echo itself, and the rolls
 * and spin played from the last seconds it played instead of the song. Made once per mix (Mixer.kt) and
 * handed to the deck's sink, which runs it on the playback thread.
 */
class MixProgram(
    val gain: Curve,
    val shelfDb: Curve = Curve.flat(0.0),
    val shelfHz: Curve = Curve.flat(200.0),
    /** The highpass's corner while it sweeps, and when (`hpFrom`..`hpTo`); off otherwise. */
    val hpHz: Curve? = null, val hpFrom: Double = 0.0, val hpTo: Double = 0.0,
    val send: Curve = Curve.flat(0.0),
    val echoDelay: Double = 0.0, val echoFeedback: Double = 0.45, val echoLevel: Double = 0.6,
    /** From, to and the slice repeated, in seconds. */
    val rolls: List<DoubleArray> = emptyList(),
    /** Backwards from `spinAt` for `spinLen` seconds, starting at `spinSpeed` times and slowing to a stop. */
    val spinAt: Double = 0.0, val spinLen: Double = 0.0, val spinSpeed: Double = 2.5,
) {
    /** The stream (playlist item) it's on, as the sink numbers them: the first it meets once handed over. */
    @Volatile var stream: Long = Long.MIN_VALUE
}

/** One biquad (Audio EQ Cookbook), one channel's state. */
private class Biquad {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

    fun reset() { x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0 }

    private fun set(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        b0 = nb0 / na0; b1 = nb1 / na0; b2 = nb2 / na0; a1 = na1 / na0; a2 = na2 / na0
    }
    /** A low shelf as Web Audio's: slope 1, `db` at and under `hz`. */
    fun lowShelf(rate: Int, hz: Double, db: Double) {
        val a = 10.0.pow(db / 40); val w = 2 * PI * hz / rate; val cw = cos(w); val alpha = sin(w) / 2 * sqrt(2.0)
        val s = 2 * sqrt(a) * alpha
        set(a * ((a + 1) - (a - 1) * cw + s), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - s),
            (a + 1) + (a - 1) * cw + s, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - s)
    }
    fun highPass(rate: Int, hz: Double, q: Double) {
        val w = 2 * PI * hz / rate; val cw = cos(w); val alpha = sin(w) / (2 * q)
        set((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
    }
    fun lowPass(rate: Int, hz: Double, q: Double) {
        val w = 2 * PI * hz / rate; val cw = cos(w); val alpha = sin(w) / (2 * q)
        set((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
    }
    fun run(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }
}

/**
 * A program run over a deck's samples, in place: interleaved floats, [n] frames from media frame [f0].
 * The last four seconds are kept for rolls and spins; a roll repeats a slice from its cue, each time
 * round fading its last 3 ms into what came just before the cue (so the start, where the beat is, stays
 * whole); a change of what plays fades over 3 ms. The computer's deckfx.js, the same arithmetic.
 */
class DeckFx(private val rate: Int, private val channels: Int, private val p: MixProgram) {
    private val hold = rate * 4
    private val ring = Array(channels) { FloatArray(hold) }
    private val shelf = Array(channels) { Biquad() }
    private val hp = Array(channels) { Biquad() }
    private val echoHp = Array(channels) { Biquad().apply { highPass(rate, 300.0, Math.sqrt(0.5)) } }
    private val echoLp = Array(channels) { Biquad().apply { lowPass(rate, 4500.0, Math.sqrt(0.5)) } }
    private val echoLen = max(1, (rate * 3.0).toInt())
    private val echo = Array(channels) { FloatArray(echoLen) }
    private var echoAt = 0
    private val echoFrames = (p.echoDelay * rate).toInt().coerceIn(1, echoLen - 1)
    private val fade = max(8, rate * 3 / 1000)

    private class Job(val roll: Boolean, val at: Long, val until: Long, val len: Long, val speed: Double)
    private val jobs = ArrayDeque<Job>().apply {
        for (r in p.rolls) add(Job(true, (r[0] * rate).toLong(), (r[1] * rate).toLong(), max(64L, (r[2] * rate).toLong()), 0.0))
        if (p.spinLen > 0) add(Job(false, (p.spinAt * rate).toLong(), ((p.spinAt + p.spinLen) * rate).toLong(), 0, p.spinSpeed))
        sortedBy { it.at }.let { clear(); addAll(it) }
    }
    private var job: Job? = null
    private var was: Job? = null
    private var since = Long.MIN_VALUE / 2
    private var last = Long.MIN_VALUE   // the frame after the last one run: a jump means a seek

    private fun switchTo(j: Job?, f: Long) { was = job; job = j; since = f }

    private fun sample(c: Int, f: Long): Float {
        val i = (((f % hold) + hold) % hold).toInt()
        return ring[c][i]
    }

    private fun read(j: Job?, f: Long, c: Int): Double {
        if (j == null) return sample(c, f).toDouble()
        val k = f - j.at
        if (j.roll) {
            val r = k / j.len; val x = k - r * j.len; val left = j.len - x
            val v = sample(c, j.at + x).toDouble()
            if (left > fade || j.at + (r + 1) * j.len >= j.until) return v
            val t = left.toDouble() / fade
            return v * t + sample(c, j.at - left) * (1 - t)
        }
        // A spin back: backwards from the cue, fast and slowing as a record does, fading as it goes.
        val len = (j.until - j.at).toDouble(); val u = min(1.0, k / len)
        val pos = j.at - j.speed * len * (1 - (1 - u).pow(3)) / 3
        val i = Math.floor(pos).toLong(); val fr = pos - i
        return (sample(c, i) * (1 - fr) + sample(c, i + 1) * fr) * min(1.0, (1 - u) / 0.35)
    }

    fun reset() {
        shelf.forEach { it.reset() }; hp.forEach { it.reset() }; echoHp.forEach { it.reset() }; echoLp.forEach { it.reset() }
        echo.forEach { it.fill(0f) }; ring.forEach { it.fill(0f) }
        job = null; was = null; since = Long.MIN_VALUE / 2; last = Long.MIN_VALUE
    }

    fun run(x: FloatArray, n: Int, f0: Long) {
        // Jumped (a seek): nothing from before it is any use. (Buffer times are in microseconds, so frames
        // either side of one can be a frame out.)
        if (last != Long.MIN_VALUE && Math.abs(f0 - last) > rate / 20) reset()
        last = f0 + n
        var shelfDb = 0.0; var shelfHz = 200.0
        for (i in 0 until n) {
            val f = f0 + i
            val t = f.toDouble() / rate
            if (i % 32 == 0) {
                val db = p.shelfDb.value(t); val hz = p.shelfHz.value(t)
                if (db != shelfDb || hz != shelfHz || i == 0) { shelfDb = db; shelfHz = hz; for (c in 0 until channels) shelf[c].lowShelf(rate, hz, db) }
                val h = p.hpHz
                if (h != null && t >= p.hpFrom && t < p.hpTo) for (c in 0 until channels) hp[c].highPass(rate, h.value(t), 1.15)
            }
            for (c in 0 until channels) ring[c][(((f % hold) + hold) % hold).toInt()] = x[i * channels + c]
            val jb = job
            if (jb != null && f >= jb.until) switchTo(null, f)
            while (jobs.isNotEmpty() && jobs.first().at <= f) {
                val j = jobs.removeFirst()
                if (j.until <= f) continue
                // One straight after another (a roll's next, shorter slice) fades from the one that just ended.
                if (since == f) job = j else switchTo(j, f)
            }
            val mix = if (f - since < fade) (f - since).toDouble() / fade else 1.0
            val g = p.gain.value(t)
            val s = p.send.value(t)
            val sweeping = p.hpHz != null && t >= p.hpFrom && t < p.hpTo
            for (c in 0 until channels) {
                var v = read(job, f, c)
                if (mix < 1) v = v * mix + read(was, f, c) * (1 - mix)
                v = shelf[c].run(v)
                if (sweeping) v = hp[c].run(v)
                val line = echo[c]
                val delayed = line[(echoAt - echoFrames + echoLen) % echoLen].toDouble()
                val e = echoLp[c].run(echoHp[c].run(delayed))
                line[echoAt] = (v * s + e * p.echoFeedback).toFloat()
                x[i * channels + c] = (v * g + e * p.echoLevel).toFloat()
            }
            echoAt = (echoAt + 1) % echoLen
        }
    }
}

/**
 * A deck's audio sink, with its mix's program run over each buffer before the player's own speed change,
 * where the buffer's time is the song's own: so a cut, a roll or the bass swap lands on the song's beat to
 * the sample, whatever the speed or the device's latency. Without a program it passes everything through.
 * A decoder's buffers are read-only, so a buffer with a program on it goes on as a worked copy.
 * It also evens songs out: each song at its own level ([levelNow]), the next taken up as its first buffer
 * comes ([levelNext]), so a song gapless after another starts at its own level to the sample.
 */
@OptIn(UnstableApi::class)
class DeckSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    @Volatile private var program: MixProgram? = null
    @Volatile private var stream: Long = 0
    private var encoding = C.ENCODING_INVALID
    private var channels = 0
    private var rate = 0
    private var fx: DeckFx? = null
    private var fxFor: MixProgram? = null
    /** What the sink was last handed and hasn't taken all of: it has to be handed the same again. */
    private var pending: ByteBuffer? = null
    private var copy: ByteBuffer = ByteBuffer.allocateDirect(0)
    private var scratch = FloatArray(0)
    /** The song playing's level and the next one's, as gains (1 leaves it be); set by the service. */
    @Volatile var levelNow = 1f
    @Volatile var levelNext = 1f
    /** The level applied, easing to [levelNow]; and whether the next stream is the first since a flush. */
    private var gain = 1f
    private var fresh = true

    /** The mix's program for the song this deck is on now; null puts it back as it plays outside a mix. */
    fun program(p: MixProgram?) {
        p?.stream = Long.MIN_VALUE
        program = p
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        encoding = if (MimeTypes.AUDIO_RAW == inputFormat.sampleMimeType) inputFormat.pcmEncoding else C.ENCODING_INVALID
        channels = inputFormat.channelCount
        rate = inputFormat.sampleRate
        fx = null; fxFor = null
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        // A new stream with nothing flushed between is the next song gapless: it takes the next one's level.
        // After a flush (a seek, a new queue) the service has already set the song's own.
        if (!fresh && outputStreamOffsetUs != stream) levelNow = levelNext
        if (fresh) gain = levelNow
        fresh = false
        stream = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun flush() {
        fx?.reset()
        pending = null
        fresh = true
        super.flush()
    }

    override fun reset() {
        pending = null
        fresh = true
        super.reset()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val give = pending ?: run {
            val p = program
            if (p != null && p.stream == Long.MIN_VALUE) p.stream = stream
            val mine = p?.takeIf { it.stream == stream }
            if (mine != null || levelNow != 1f || gain != 1f) runOn(buffer, presentationTimeUs, mine) ?: buffer else buffer
        }
        val taken = super.handleBuffer(give, presentationTimeUs, encodedAccessUnitCount)
        pending = if (taken) null else give
        return taken
    }

    /** The buffer with the program run over it, as a copy; null to hand the buffer on as it is. */
    private fun runOn(buffer: ByteBuffer, ptsUs: Long, p: MixProgram?): ByteBuffer? {
        val bytes = when (encoding) { C.ENCODING_PCM_16BIT -> 2; C.ENCODING_PCM_FLOAT -> 4; else -> return null }
        if (channels <= 0 || rate <= 0) return null
        if (p != null && fxFor !== p) {
            fx = DeckFx(rate, channels, p); fxFor = p
            if (com.verza.BuildConfig.DEBUG) android.util.Log.d("VerzaMix", "program on at ${"%.3f".format((ptsUs - stream) / 1e6)} s of the song ($rate Hz, $channels ch, enc $encoding)")
        }
        val start = buffer.position()
        val size = buffer.limit() - start
        val frames = size / (bytes * channels)
        if (frames <= 0) return null
        val n = frames * channels
        if (scratch.size < n) scratch = FloatArray(n)
        val src = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if (bytes == 2) for (i in 0 until n) scratch[i] = src.getShort(start + 2 * i) / 32768f
        else for (i in 0 until n) scratch[i] = src.getFloat(start + 4 * i)
        if (p != null) fx?.run(scratch, frames, Math.round((ptsUs - stream) * rate / 1_000_000.0))
        level(frames)
        if (copy.capacity() < size) copy = ByteBuffer.allocateDirect(size).order(ByteOrder.LITTLE_ENDIAN)
        copy.clear()
        copy.limit(size)
        if (bytes == 2) for (i in 0 until n) copy.putShort(2 * i, (scratch[i] * 32768f).toInt().coerceIn(-32768, 32767).toShort())
        else for (i in 0 until n) copy.putFloat(4 * i, scratch[i])
        // Bytes past the last whole frame (none, for a decoder's PCM) go on as they were.
        for (i in frames * bytes * channels until size) copy.put(i, buffer.get(start + i))
        copy.position(0)
        return copy
    }

    /** The song's level over [scratch], eased over about 100 ms when it changes, softly held under full scale. */
    private fun level(frames: Int) {
        val target = levelNow
        if (target == 1f && gain == 1f) return
        val step = 10f / rate
        for (f in 0 until frames) {
            if (gain != target) gain = if (gain < target) minOf(target, gain + step) else maxOf(target, gain - step)
            for (c in 0 until channels) {
                val i = f * channels + c
                scratch[i] = if (gain > 1f) soft(scratch[i] * gain) else scratch[i] * gain
            }
        }
    }

    /** Above 0.9 a lifted song is bent toward full scale rather than clipped. */
    private fun soft(x: Float): Float {
        val a = kotlin.math.abs(x)
        if (a <= 0.9f) return x
        return kotlin.math.sign(x) * (0.9f + 0.1f * kotlin.math.tanh((a - 0.9f) / 0.1f))
    }
}
