package com.verza.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Where a song's beats and bars fall near its start and its end, and how to go from one song into the
 * next on them (Mix like a DJ, Mixer.kt). The computer's beats.js, step for step, so both find the same
 * beats and pick from the same moves; BeatsTest runs the computer's drum tracks through it.
 *
 * The beats are found the standard way: how sharply each of 24 bands gets louder (the onset strength),
 * the beat's length from where that repeats (autocorrelation, leaning toward 120 BPM), then the beats
 * themselves by dynamic programming (Ellis, 2007), which lets a drummer drift. Where bars start comes from
 * the kick on 1 and 3, the snare on 2 and 4, and the sound changing most on 1. That last part is the
 * weakest, and assumes 4/4.
 */
object Beats {
    const val N = 1024          // FFT size: about 46 ms at 22 kHz
    const val H = 256           // hop: about 11.6 ms
    private const val BANDS = 24
    private const val LAG = 2   // frames between the two spectra an onset is measured across
    private const val LOW_HZ = 150.0
    private const val HIGH_HZ = 1500.0
    const val MAX_STRETCH = 0.08

    // How much each says where a bar starts, tried against 182 songs: the kick counts most.
    private const val W_LOW = 1.5
    private const val W_HIGH = 1.0
    private const val W_CHANGE = 1.0
    private const val W_EDGE = 0.3

    /** JavaScript's Math.round: halves up. */
    private fun round(x: Double): Int = floor(x + 0.5).toInt()

    // ── an FFT, two real frames at once ──
    private class Fft(val rev: IntArray, val cos: DoubleArray, val sin: DoubleArray)
    private val ffts = HashMap<Int, Fft>()
    @Synchronized private fun fftOf(n: Int): Fft = ffts.getOrPut(n) {
        val bits = (ln(n.toDouble()) / ln(2.0)).roundToInt()
        val rev = IntArray(n) { i -> var r = 0; for (b in 0 until bits) r = r or (((i shr b) and 1) shl (bits - 1 - b)); r }
        Fft(rev, DoubleArray(n / 2) { cos(2 * PI * it / n) }, DoubleArray(n / 2) { -kotlin.math.sin(2 * PI * it / n) })
    }
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        val p = fftOf(n)
        for (i in 0 until n) {
            val j = p.rev[i]
            if (j > i) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var size = 2
        while (size <= n) {
            val half = size shr 1; val step = n / size
            var i = 0
            while (i < n) {
                var k = 0
                for (j in 0 until half) {
                    val a = i + j; val b = a + half
                    val tr = re[b] * p.cos[k] - im[b] * p.sin[k]
                    val ti = re[b] * p.sin[k] + im[b] * p.cos[k]
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                    k += step
                }
                i += size
            }
            size = size shl 1
        }
    }

    // ── what each frame sounds like ──
    class Features(
        val rate: Double, val fps: Double, val frames: Int,
        val flux: FloatArray, val low: FloatArray, val high: FloatArray,
        val db: FloatArray, val L: FloatArray, val power: FloatArray,
    )

    fun features(pcm: ShortArray, rate: Int): Features = features(pcm.size, rate) { pcm[it] / 32768.0 }
    fun features(pcm: FloatArray, rate: Int): Features = features(pcm.size, rate) { pcm[it].toDouble() }

    /** Per frame of H samples: each band's level (dB), the onset strength over all, low and high bands, and loudness. */
    private inline fun features(len: Int, rate: Int, sample: (Int) -> Double): Features {
        val frames = max(0, Math.floorDiv(len - N, H) + 1)
        val win = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
        val binHz = rate.toDouble() / N
        val top = min(rate * 0.45, 11000.0); val bottom = 30.0
        val band = IntArray(N / 2 + 1) { -1 }
        val centre = DoubleArray(BANDS)
        var lastBin = 0
        for (b in 0 until BANDS) {
            val lo = bottom * (top / bottom).pow(b.toDouble() / BANDS)
            val hi = bottom * (top / bottom).pow((b + 1).toDouble() / BANDS)
            val from = max(lastBin + (if (b > 0) 1 else 0), max(1, round(lo / binHz)))
            val to = max(from, round(hi / binHz))
            var k = from
            while (k <= to && k <= N / 2) { band[k] = b; k++ }
            lastBin = to
            centre[b] = (lo + hi) / 2
        }
        val e = FloatArray(frames * BANDS)
        val power = FloatArray(frames)
        val re = DoubleArray(N); val im = DoubleArray(N)
        var t = 0
        while (t < frames) {
            val two = t + 1 < frames
            val a0 = t * H; val b0 = (t + 1) * H
            for (i in 0 until N) {
                re[i] = sample(a0 + i) * win[i]
                im[i] = if (two) sample(b0 + i) * win[i] else 0.0
            }
            fft(re, im)
            for (k in 1..N / 2) {
                val nk = (N - k) % N
                val ar = re[k] + re[nk]; val ai = im[k] - im[nk]
                val br = im[k] + im[nk]; val bi = re[k] - re[nk]
                val pa = (ar * ar + ai * ai) / 4; val pb = (br * br + bi * bi) / 4
                power[t] = (power[t] + pa).toFloat()
                if (two) power[t + 1] = (power[t + 1] + pb).toFloat()
                val bd = band[k]
                if (bd < 0) continue
                e[t * BANDS + bd] = (e[t * BANDS + bd] + pa).toFloat()
                if (two) e[(t + 1) * BANDS + bd] = (e[(t + 1) * BANDS + bd] + pb).toFloat()
            }
            t += 2
        }
        var mx = 0f
        for (v in e) if (v > mx) mx = v
        val floorE = max(mx * 1e-8, 1e-20)
        val l = FloatArray(e.size) { (10 * log10(max(e[it].toDouble(), floorE))).toFloat() }
        val flux = FloatArray(frames); val low = FloatArray(frames); val high = FloatArray(frames)
        var nLow = 0; var nHigh = 0
        for (b in 0 until BANDS) { if (centre[b] < LOW_HZ) nLow++ else if (centre[b] > HIGH_HZ) nHigh++ }
        for (f in LAG until frames) {
            var all = 0.0; var lo = 0.0; var hi = 0.0
            for (b in 0 until BANDS) {
                val d = l[f * BANDS + b].toDouble() - l[(f - LAG) * BANDS + b]
                if (d <= 0) continue
                all += d
                if (centre[b] < LOW_HZ) lo += d else if (centre[b] > HIGH_HZ) hi += d
            }
            flux[f] = (all / BANDS).toFloat(); low[f] = (lo / max(1, nLow)).toFloat(); high[f] = (hi / max(1, nHigh)).toFloat()
        }
        val db = FloatArray(frames) { (10 * log10(power[it] + 1e-12)).toFloat() }
        return Features(rate.toDouble(), rate.toDouble() / H, frames, flux, low, high, db, l, power)
    }

    /** Seconds at a (fractional) frame: the middle of its window. */
    private fun timeOf(f: Features, fr: Double) = (fr * H + N / 2) / f.rate
    private fun frameOf(f: Features, t: Double) = max(0, min(f.frames, round((t * f.rate - N / 2) / H)))

    // ── how loud, and where the music starts and stops ──
    private fun smoothDb(power: FloatArray, w: Int): FloatArray {
        val n = power.size
        val out = FloatArray(n)
        var s = 0.0
        for (i in 0 until min(n, w)) s += power[i]
        for (i in 0 until n) {
            val a = i - w - 1; val b = i + w
            if (b < n) s += power[b]
            if (a >= 0) s -= power[a]
            val cnt = min(n - 1, b) - max(0, a + 1) + 1
            out[i] = (10 * log10(max(s, 0.0) / cnt + 1e-12)).toFloat()
        }
        return out
    }

    /**
     * The song's usual level, where its music starts, the last moment it's still near that level
     * (`endLoud`: the start of a fade, or a last chord), where it falls silent (`end`); and where it
     * can first be heard (`head`, even a quiet intro) and last be heard (`tail`, 40 dB down).
     */
    class Loudness(val level: Double, val start: Double, val endLoud: Double, val end: Double, val head: Double, val tail: Double)

    fun loudness(f: Features): Loudness {
        val sorted = f.db.copyOf().also { it.sort() }
        val loudest = sorted.lastOrNull()?.toDouble()?.takeIf { it != 0.0 } ?: -120.0
        val heard = sorted.filter { it > loudest - 60 }
        val level = if (heard.isNotEmpty()) heard[floor(heard.size * 0.7).toInt()].toDouble() else loudest
        val short = smoothDb(f.power, round(f.fps * 0.05))
        val long = smoothDb(f.power, round(f.fps * 0.5))
        var s = 0
        while (s < f.frames && short[s] < level - 25) s++
        var el = f.frames - 1
        while (el > s && long[el] < level - 9) el--
        var e = f.frames - 1
        while (e > el && short[e] < level - 45) e--
        var h = 0
        while (h < s && short[h] < level - 45) h++
        var tl = e
        while (tl > el && short[tl] < level - 40) tl--
        return Loudness(
            level, timeOf(f, max(0, s - LAG).toDouble()), timeOf(f, el.toDouble()), timeOf(f, e.toDouble()),
            timeOf(f, max(0, h - LAG).toDouble()), timeOf(f, min(f.frames - 1, tl + 1).toDouble()),
        )
    }

    // ── the beat ──
    private class Stats(val mean: Double, val sd: Double)
    private fun stats(x: FloatArray, a: Int, b: Int): Stats {
        var s = 0.0; var s2 = 0.0
        for (i in a until b) { s += x[i]; s2 += x[i].toDouble() * x[i] }
        val n = max(1, b - a); val mean = s / n
        return Stats(mean, sqrt(max(0.0, s2 / n - mean * mean)))
    }

    /** The beat's length in frames over [a, b): the autocorrelation's best peak, nearer 120 BPM preferred. */
    fun period(o: FloatArray, a: Int, b: Int, fps: Double, hint: Double = 0.0): Double {
        val minLag = floor(fps * 60 / 210).toInt(); val maxLag = ceil(fps * 60 / 55).toInt()
        if (b - a < maxLag * 6) return 0.0
        val mean = stats(o, a, b).mean
        val top = maxLag * 4 + 1
        val ac = DoubleArray(top + 2)
        for (lag in minLag - 1..top) {
            var s = 0.0
            for (t in a + lag until b) s += (o[t] - mean) * (o[t - lag] - mean)
            ac[lag] = s / (b - a - lag)
        }
        fun at(i: Int) = if (i in ac.indices) ac[i].takeIf { !it.isNaN() } ?: 0.0 else 0.0
        fun near(x: Double): Double { val c = round(x); return max(at(c - 1), max(at(c), at(c + 1))) }
        var best = Double.NEGATIVE_INFINITY; var found = 0.0
        for (lag in minLag..maxLag) {
            if (ac[lag] < ac[lag - 1] || ac[lag] < ac[lag + 1]) continue
            // Where the peak really is, between frames: its multiples are looked for from there.
            val y0 = ac[lag - 1]; val y1 = ac[lag]; val y2 = ac[lag + 1]; val den = y0 - 2 * y1 + y2
            val d = if (den < 0) max(-0.5, min(0.5, 0.5 * (y0 - y2) / den)) else 0.0
            val exact = lag + d; val peak = y1 - 0.25 * (y0 - y2) * d
            val bpm = 60 * fps / exact
            val v = (peak + 0.5 * max(0.0, near(exact * 2)) + 0.5 * max(0.0, near(exact * 4))) *
                exp(-0.5 * (ln(bpm / 120) / ln(2.0)).pow(2)) * (if (hint != 0.0 && abs(exact / hint - 1) < 0.06) 1.5 else 1.0)
            if (v > best) { best = v; found = exact }
        }
        return found
    }

    class Track(val beats: DoubleArray, val local: DoubleArray)

    /** The beats over [a, b), as fractional frames: Ellis's dynamic programme. */
    fun track(o: FloatArray, a: Int, b: Int, p: Double): Track {
        val n = b - a
        val sd = stats(o, a, b).sd
        val local = DoubleArray(n)
        val r = round(p)
        val g = DoubleArray(2 * r + 1) { exp(-0.5 * ((it - r) * 32 / p).pow(2)) }
        for (i in 0 until n) {
            var s = 0.0
            for (k in -r..r) { val j = i + k; if (j in 0 until n) s += g[k + r] * o[a + j] }
            local[i] = s / (if (sd != 0.0) sd else 1.0)
        }
        val lo = round(p / 2); val hi = round(2 * p); val tight = 100.0
        val cost = DoubleArray(hi + 1)
        for (d in lo..hi) cost[d] = -tight * ln(d / p).pow(2)
        val cum = DoubleArray(n); val back = IntArray(n) { -1 }
        var localMax = 0.0
        for (i in 0 until n) if (local[i] > localMax) localMax = local[i]
        var first = true
        for (i in 0 until n) {
            var best = Double.NEGATIVE_INFINITY; var arg = -1
            for (d in lo..hi) {
                val j = i - d
                val s = cost[d] + (if (j >= 0) cum[j] else 0.0)
                if (s > best) { best = s; arg = j }
            }
            cum[i] = local[i] + best
            if (first && local[i] < 0.01 * localMax) back[i] = -1 else { back[i] = arg; first = false }
        }
        // The last beat: the latest peak of the running score that stands out from the others.
        val peaks = ArrayList<Int>()
        for (i in 1 until n - 1) if (cum[i] > cum[i - 1] && cum[i] >= cum[i + 1]) peaks.add(i)
        if (peaks.isEmpty()) return Track(DoubleArray(0), local)
        val med = peaks.map { cum[it] }.sorted()[peaks.size / 2]
        var last = peaks.last()
        for (q in peaks.indices.reversed()) if (cum[peaks[q]] * 2 > med) { last = peaks[q]; break }
        val beats = ArrayList<Int>()
        var i = last
        while (i >= 0) { beats.add(i); i = back[i] }
        beats.reverse()
        // To a fraction of a frame, from the shape of the onset around each.
        val exact = DoubleArray(beats.size) { k ->
            val j = beats[k]
            if (j <= 0 || j >= n - 1) (a + j).toDouble() else {
                val y0 = local[j - 1]; val y1 = local[j]; val y2 = local[j + 1]; val den = y0 - 2 * y1 + y2
                a + j + (if (den < 0) max(-0.5, min(0.5, 0.5 * (y0 - y2) / den)) else 0.0)
            }
        }
        return Track(exact, local)
    }

    /** The slope and intercept of the line through (k, xs[k]) for k in [i, j]: a steady tempo's beat length. */
    class Line(val slope: Double, private val icpt: Double) { fun at(k: Double) = icpt + slope * k }
    fun line(xs: DoubleArray, i: Int, j: Int): Line {
        val n = j - i + 1
        var sk = 0.0; var st = 0.0; var skk = 0.0; var skt = 0.0
        for (k in i..j) { sk += k; st += xs[k]; skk += k.toDouble() * k; skt += k * xs[k] }
        val slope = (n * skt - sk * st) / (n * skk - sk * sk)
        return Line(slope, (st - slope * sk) / n)
    }
    /** Beats as a drummer's steady hand, not as found: each on the line through the dozen round it. */
    private fun smooth(xs: DoubleArray) = DoubleArray(xs.size) { k -> line(xs, max(0, k - 6), min(xs.size - 1, k + 6)).at(k.toDouble()) }
    private fun median(xs: List<Double>) = if (xs.isEmpty()) 0.0 else xs.sorted()[xs.size / 2]
    private fun peakNear(x: FloatArray, fr: Int, r: Int): Double {
        var m = 0.0
        for (i in max(0, fr - r)..min(x.size - 1, fr + r)) if (x[i] > m) m = x[i].toDouble()
        return m
    }
    private fun zscore(xs: DoubleArray): DoubleArray {
        val n = xs.size
        var s = 0.0; var s2 = 0.0
        for (x in xs) { s += x; s2 += x * x }
        val mean = s / n; val sd = sqrt(max(1e-12, s2 / n - mean * mean))
        return DoubleArray(n) { (xs[it] - mean) / sd }
    }

    /** Which of the first four beats starts a bar: a kick and no snare, and the sound changing most. */
    private fun downbeat(f: Features, frames: DoubleArray, firstStrong: Int): Pair<Int, Double> {
        val n = frames.size
        if (n < 8) return 0 to 0.0
        val fr = IntArray(n) { round(frames[it]) }
        val lowAt = DoubleArray(n) { peakNear(f.low, fr[it], 2) }
        val highAt = DoubleArray(n) { peakNear(f.high, fr[it], 2) }
        val change = ArrayList<Double>().apply { add(0.0) }
        var prev: DoubleArray? = null
        for (k in 0 until n - 1) {
            val a = fr[k]; val b = max(a + 1, fr[k + 1])
            val mean = DoubleArray(BANDS)
            var t = a
            while (t < b && t < f.frames) { for (j in 0 until BANDS) mean[j] += f.L[t * BANDS + j]; t++ }
            for (j in 0 until BANDS) mean[j] /= (b - a)
            prev?.let { pv -> var d = 0.0; for (j in 0 until BANDS) d += (mean[j] - pv[j]).pow(2); change.add(sqrt(d)) }
            prev = mean
        }
        while (change.size < n) change.add(0.0)
        val zl = zscore(lowAt); val zh = zscore(highAt); val zc = zscore(change.toDoubleArray())
        val score = DoubleArray(4); val count = IntArray(4)
        for (k in 0 until n) { score[k % 4] += W_LOW * zl[k] - W_HIGH * zh[k] + W_CHANGE * zc[k]; count[k % 4]++ }
        for (q in 0 until 4) score[q] = score[q] / max(1, count[q]) + (if (firstStrong >= 0 && firstStrong % 4 == q) W_EDGE else 0.0)
        val order = (0..3).sortedByDescending { score[it] }
        return order[0] to score[order[0]] - score[order[1]]
    }

    class Region(val beats: DoubleArray, val bpm: Double, val ibi: Double, val cv: Double, val salience: Double, val downbeat: Int, val sure: Double)

    /** The beats over [a, b) and how steady they are between `from` and `to` seconds. */
    private fun region(f: Features, a: Int, b: Int, from: Double, to: Double, hint: Double): Region? {
        if (b - a < f.fps * 8) return null
        val p = period(f.flux, a, b, f.fps, hint)
        if (p == 0.0) return null
        val found = track(f.flux, a, b, p)
        val local = found.local
        // A beat within one of the stretch's edges was placed with half its onset cut off; and the first
        // and last can land wherever the stretch ended: drop those, and any others that don't keep time.
        var beats = found.beats.filter { it - a >= 0.75 * p && b - it >= 0.75 * p }
        if (beats.size > 8) {
            val g = median(beats.drop(1).mapIndexed { k, x -> x - beats[k] })
            var i = 0; var j = beats.size
            while (j - i > 8 && abs(beats[i + 1] - beats[i] - g) > 0.2 * g) i++
            while (j - i > 8 && abs(beats[j - 1] - beats[j - 2] - g) > 0.2 * g) j--
            beats = beats.subList(i, j)
        }
        if (beats.size < 8) return null
        // On the off-beats (a guitar's strums can pull the beats there)? The kick says where the beat is.
        var kickOn = 0.0; var kickOff = 0.0
        for (k in 0 until beats.size - 1) {
            kickOn += peakNear(f.low, round(beats[k]), 1)
            kickOff += peakNear(f.low, round((beats[k] + beats[k + 1]) / 2), 1)
        }
        if (kickOff > kickOn * 1.3) { val bs = beats; beats = bs.dropLast(1).mapIndexed { k, x -> (x + bs[k + 1]) / 2 } }
        val times = smooth(DoubleArray(beats.size) { timeOf(f, beats[it]) })
        val inside = times.indices.filter { times[it] >= from && times[it] <= to }
        if (inside.size < 8) return null
        // How steady: the beats as found (not smoothed) against their median spacing.
        val raw = beats.map { timeOf(f, it) }
        val ibis = (1 until inside.size).map { raw[inside[it]] - raw[inside[it - 1]] }
        val gap = median(ibis)
        var dev = 0.0
        for (x in ibis) dev += (x - gap).pow(2)
        val cv = sqrt(dev / ibis.size) / gap
        val ibi = line(times, inside.first(), inside.last()).slope
        // How much stronger the onsets are on the beats than everywhere else in the same stretch.
        val fa = round(beats[inside.first()]) - a; val fb = round(beats[inside.last()]) - a
        var all = 0.0
        for (i in fa..fb) all += local.getOrElse(i) { 0.0 }
        all /= max(1, fb - fa + 1)
        fun on(k: Int) = local.getOrElse(round(beats[k]) - a) { 0.0 }
        var onSum = 0.0
        for (k in inside) onSum += on(k)
        onSum /= inside.size
        val strong = median(inside.map(::on)) * 0.5
        val firstStrong = inside.firstOrNull { on(it) >= strong } ?: -1
        val (phase, sure) = downbeat(f, beats.toDoubleArray(), firstStrong)
        return Region(times, 60 / ibi, ibi, cv, if (all > 0) onSum / all else 0.0, phase, sure)
    }

    /** A song: how long, where its music starts and stops, and its beats near its start and its end. */
    class Song(
        val duration: Double, val level: Double, val start: Double, val endLoud: Double, val end: Double,
        val head: Double, val tail: Double, val intro: Region?, val outro: Region?,
    )

    fun analyse(pcm: ShortArray, rate: Int): Song = judge(features(pcm, rate), pcm.size.toDouble() / rate)
    fun analyse(pcm: FloatArray, rate: Int): Song = judge(features(pcm, rate), pcm.size.toDouble() / rate)

    fun judge(f: Features, duration: Double): Song {
        val l = loudness(f)
        val hint = period(f.flux, frameOf(f, l.start), frameOf(f, l.endLoud), f.fps)
        val introTo = min(l.endLoud, l.start + 60)
        val intro = region(f, frameOf(f, l.start), frameOf(f, introTo + 2), l.start, introTo, hint)
        val outroFrom = max(l.start, l.endLoud - 70)
        val outro = region(f, frameOf(f, outroFrom), frameOf(f, l.end + 1), outroFrom, l.endLoud, hint)
        return Song(duration, l.level, l.start, l.endLoud, l.end, l.head, l.tail, intro, outro)
    }

    // ── mixing two songs ──
    // Steady: the beats within 5% of each other and clearly stronger than the rest.
    fun steady(r: Region?) = r != null && r.beats.size >= 16 && r.cv < 0.05 && r.salience >= 1.5

    /** Where `t` falls among `beats`, as a fractional beat number; before or after them, extrapolated. */
    fun phaseAt(beats: DoubleArray, t: Double): Double {
        val n = beats.size
        if (n < 2) return 0.0
        val edge = min(4, n - 1)
        if (t <= beats[0]) return (t - beats[0]) / ((beats[edge] - beats[0]) / edge)
        if (t >= beats[n - 1]) return n - 1 + (t - beats[n - 1]) / ((beats[n - 1] - beats[n - 1 - edge]) / edge)
        var lo = 0; var hi = n - 1
        while (hi - lo > 1) { val mid = (lo + hi) shr 1; if (beats[mid] <= t) lo = mid else hi = mid }
        return lo + (t - beats[lo]) / (beats[hi] - beats[lo])
    }
    /** The time of fractional beat number `k`, the inverse of phaseAt. */
    fun timeAt(beats: DoubleArray, k: Double): Double {
        val n = beats.size; val edge = min(4, n - 1)
        if (k <= 0) return beats[0] + k * (beats[edge] - beats[0]) / edge
        if (k >= n - 1) return beats[n - 1] + (k - n + 1) * (beats[n - 1] - beats[n - 1 - edge]) / edge
        val i = floor(k).toInt()
        return beats[i] + (k - i) * (beats[i + 1] - beats[i])
    }

    /** How `a` ends on its own beat: fading, loud to the end of its file, or on a last chord. */
    class Ending(val kind: String, val kEnd: Int, val beat: Double, val beats: DoubleArray, val downbeat: Int) {
        fun bar(k: Int) = timeAt(beats, downbeat + 4.0 * k)
    }
    fun ending(a: Song): Ending? {
        val o = a.outro
        if (!steady(o)) return null
        o!!
        val loud = o.beats.filter { it <= a.endLoud }.toDoubleArray()
        if (loud.size < 9) return null
        val toEnd = a.duration - a.endLoud; val fadeLen = a.end - a.endLoud
        val kind = if (toEnd < 1) "loud" else if (fadeLen > 4) "fade" else "hard"
        fun kAt(t: Double) = (phaseAt(o.beats, t) - o.downbeat) / 4
        val kEnd = if (kind == "loud") floor(kAt(a.endLoud - 0.05)).toInt() else ceil(kAt(a.endLoud)).toInt()
        val beat = line(loud, max(0, loud.size - 17), loud.size - 1).slope
        return Ending(kind, kEnd, beat, o.beats, o.downbeat)
    }
    /** Where `b`'s music starts on its own beat: its first bar at or after the music starts, and its beat there. */
    class Opening(val entryIn: Double, val beat: Double)
    fun opening(b: Song): Opening? {
        val i = b.intro
        if (!steady(i)) return null
        i!!
        val loud = i.beats.filter { it >= b.start - 0.1 }.toDoubleArray()
        if (loud.size < 9) return null
        val kIn = ceil((phaseAt(i.beats, b.start - 0.08) - i.downbeat) / 4).toInt()
        return Opening(timeAt(i.beats, i.downbeat + 4.0 * kIn), line(loud, 0, min(16, loud.size - 1)).slope)
    }

    /**
     * A way from `a` into `b`, its times in `a`'s own (seconds) unless named for `b`: where `b` starts
     * (`startAt`), from where in itself (`from`) and how fast against `a` (`rate`); the first moment the
     * mix does anything (`first`), when `a` is done (`end`). A blend (`sync`) holds `b` on `a`'s beat.
     */
    data class Plan(
        val move: String = "blend", val kind: String = "fade", val bars: Int = 0,
        val rate: Double = 1.0, val m: Double = 1.0,
        val startAt: Double = 0.0, val first: Double = 0.0, val from: Double = 0.0,
        val entry: Double = 0.0, val entryIn: Double = 0.0, val end: Double = 0.0,
        val swap: Double = 0.0, val next: Double = 0.0,
        val beat: Double = 0.0, val beatIn: Double = 0.0, val bpm: Double = 0.0, val bpmIn: Double = 0.0,
        val sync: Boolean = false, val cut: Double = 0.0, val throwAt: Double = 0.0,
        /** A roll's stages: from, to, and the slice repeated, all in `a`. */
        val rolls: List<DoubleArray> = emptyList(), val sweepFrom: Double = 0.0, val sweepTo: Double = 0.0,
        val spinAt: Double = 0.0, val spinLen: Double = 0.0, val fade: Double = 0.0,
    )

    /**
     * How to blend `a` (playing) into `b` on the beat. Three kinds of ending: one that fades gets eight
     * bars, one loud to the end of its file four, one that stops on a last chord none (`b` on the next
     * bar while the chord rings). Null when they don't fit.
     */
    fun plan(a: Song, b: Song, after: Double = 0.0): Plan? {
        val e = ending(a) ?: return null
        val s = opening(b) ?: return null
        val ibiOut = e.beat; val ibiIn = s.beat
        var m = 1.0; var rate = ibiIn / ibiOut
        for (x in doubleArrayOf(2.0, 0.5)) { val r = ibiIn / (ibiOut * x); if (abs(ln(r)) < abs(ln(rate))) { m = x; rate = r } }
        if (!(abs(rate - 1) <= MAX_STRETCH)) return null
        val entryIn = s.entryIn
        val from = max(0.0, min(b.start, entryIn) - 0.05)
        val tries = when (e.kind) { "fade" -> intArrayOf(8, 4, 2); "loud" -> intArrayOf(4, 2); else -> intArrayOf(0) }
        for (bars in tries) {
            val entry = e.bar(e.kEnd - bars)
            val startAt = entry - (entryIn - from) / rate
            if (startAt < after) continue
            if (bars > 0 && entry < e.beats[0]) continue   // a's beats have to be known all through the overlap
            val end = if (bars > 0) e.bar(e.kEnd) else e.bar(e.kEnd) + ibiOut
            return Plan(
                kind = e.kind, bars = bars, rate = rate, m = m, startAt = startAt, first = startAt, from = from,
                entry = entry, entryIn = entryIn, end = end,
                swap = if (bars >= 2) e.bar(e.kEnd - bars / 2) else entry,
                next = if (bars >= 2) e.bar(e.kEnd - bars / 2 + 1) else end,
                beat = ibiOut, beatIn = ibiIn, bpm = 60 / ibiOut, bpmIn = 60 / ibiIn,
            )
        }
        return null
    }

    /** How far `b` is from where it should be, in seconds of `b` (ahead is positive), with `a` at `ta` and `b` at `tb`. */
    fun drift(a: Song, b: Song, p: Plan, ta: Double, tb: Double): Double {
        val ib = b.intro!!.beats; val ob = a.outro!!.beats
        val want = phaseAt(ib, p.entryIn) + (phaseAt(ob, ta) - phaseAt(ob, p.entry)) / p.m
        return (phaseAt(ib, tb) - want) * p.beatIn
    }
    /** Where in `b` it should be when `a` is at `ta`: `b`'s beats running on from its entry as `a`'s do. */
    fun inB(a: Song, b: Song, p: Plan, ta: Double): Double {
        if (!p.sync) return p.from + (ta - p.startAt) * p.rate
        val ib = b.intro!!.beats; val ob = a.outro!!.beats
        return timeAt(ib, phaseAt(ib, p.entryIn) + (phaseAt(ob, ta) - phaseAt(ob, p.entry)) / p.m)
    }

    // ── what a DJ does between two songs ──
    // Not only blends: a roll into the drop, an echo, a spin back; a switch on a beat of silence; a chord
    // left to ring. Which one, varies from mix to mix.
    private const val SPIN_BEATS = 2.0
    private const val SPIN_MIN = 0.6
    private const val SPIN_MAX = 1.1

    /** A number in [0, 1) from a seed (mulberry32, as beats.js). */
    fun rng(seed: Long): Double {
        var t = seed.toInt() + 0x6D2B79F5
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return (t xor (t ushr 14)).toUInt().toDouble() / 4294967296.0
    }

    /** Where `b` starts, at its own speed, for its first bar to land on `at` in `a`; or its first sound. */
    private fun landing(b: Song, at: Double): Plan {
        val s = opening(b)
        if (s != null) {
            val from = max(0.0, min(b.head, s.entryIn) - 0.02)
            if (s.entryIn - from <= 4 * s.beat + 0.05) return Plan(startAt = at - (s.entryIn - from), from = from, entry = at, entryIn = s.entryIn)
        }
        val from = max(0.0, b.head - 0.02)
        return Plan(startAt = at, from = from, entry = at, entryIn = from)
    }

    /** Straight from `a` into `b`, no silence between: `b` from its first sound where `a`'s last is, or a fade over the two. */
    fun straight(a: Song, b: Song, after: Double = 0.0, fade: Double = 0.0): Plan? {
        val f = max(0.0, min(fade, (a.tail - a.head) / 2))
        // At the very end of the file the deck's own end could come first, so a moment before it.
        val startAt = min(a.tail - f, a.duration - 0.12)
        if (!(startAt >= after)) return null
        val from = max(0.0, b.head - 0.02)
        return Plan(move = "straight", kind = "straight", fade = f, startAt = startAt, first = startAt, from = from, entry = startAt, entryIn = from, cut = a.tail, end = a.tail + 0.05)
    }

    /**
     * How a DJ would take `a` into `b`: one of the moves, picked with `seed`, a trick not twice running
     * (`last`). `fx` says a deck can roll and spin. `only` asks for one move (tests). Without a steady
     * beat at the end of `a`, straight; null when not even that fits.
     */
    fun dj(a: Song, b: Song, after: Double = 0.0, seed: Long = 0, last: String = "", fade: Double = 0.0, fx: Boolean = true, only: String? = null): Plan? {
        val e = ending(a) ?: return if (only != null && only != "straight") null else straight(a, b, after, fade)
        val beat = e.beat
        fun beatAt(k: Double) = timeAt(e.beats, e.downbeat + k)
        if (e.kind == "hard") {
            if (only != null && only != "chord") return null
            // On the next bar while the chord rings; one that stops dead, on the next beat after it's gone.
            val d = min(e.bar(e.kEnd), timeAt(e.beats, ceil(phaseAt(e.beats, a.tail - 0.05))))
            val l = landing(b, d)
            if (!(l.startAt >= after)) return straight(a, b, after, fade)
            return l.copy(move = "chord", kind = "hard", beat = beat, bpm = 60 / beat, cut = d, end = d + beat, first = l.startAt)
        }
        val p = plan(a, b, after)
        val kD = if (e.kind == "loud") e.kEnd else e.kEnd - 1   // the bar a drop comes on: before a fade starts
        val d = e.bar(kD)
        fun drop(move: String, at: Double, fxFrom: Double, extra: (Plan) -> Plan): Plan? {
            val l = landing(b, at)
            if (!(l.startAt >= after) || !(fxFrom >= after)) return null
            return extra(l.copy(move = move, kind = e.kind, beat = beat, bpm = 60 / beat, first = min(l.startAt, fxFrom)))
        }
        val make = mapOf<String, () -> Plan?>(
            "blend" to { p?.copy(move = "blend", sync = true, first = p.startAt) },
            // On the beat before the basses swap the old song stops: a beat of the new one alone, then all of it.
            "cut" to { p?.copy(move = "cut", sync = true, first = p.startAt, cut = p.swap - p.beat, end = p.swap + 0.02) },
            "echo" to {
                if (p != null) p.copy(move = "echo", sync = true, first = p.startAt, throwAt = p.next - p.beat, cut = p.next, end = p.next + 0.05)
                else drop("echo", d, d - beat) { it.copy(throwAt = d - beat, cut = d, end = d + 0.05) }
            },
            "roll" to roll@{
                if (!fx || opening(b) == null) return@roll null
                val k0 = 4.0 * (kD - 1)
                if (beatAt(k0) < e.beats[0]) return@roll null
                // The bar before the drop: its first beat twice, then halves, quarters and eighths of a beat.
                fun t(j: Double) = beatAt(k0 + j)
                fun len(j: Double) = t(j + 1) - t(j)
                val rolls = listOf(doubleArrayOf(t(0.0), t(2.0), len(0.0)), doubleArrayOf(t(2.0), t(3.0), len(2.0) / 2),
                    doubleArrayOf(t(3.0), t(3.5), len(3.0) / 4), doubleArrayOf(t(3.5), d, len(3.0) / 8))
                drop("roll", d, t(0.0)) { it.copy(rolls = rolls, sweepFrom = t(0.0), sweepTo = d, cut = d, end = d + 0.05) }
            },
            "spin" to spin@{
                if (!fx || p != null || opening(b) == null) return@spin null
                val len = max(SPIN_MIN, min(SPIN_MAX, SPIN_BEATS * beat))
                drop("spin", d + len, d) { it.copy(spinAt = d, spinLen = len, cut = d + len, end = d + len + 0.05) }
            },
            "straight" to { if (p != null) null else straight(a, b, after, fade) },
        )
        if (only != null) return make[only]?.invoke()
        // How often each, of what fits: a blend most, when the two can blend.
        val weights = LinkedHashMap<String, Int>().apply {
            if (p != null) { put("blend", 4); put("cut", 2); put("echo", 2); put("roll", 2) }
            else { put("echo", 4); put("roll", 2); put("spin", 2); put("straight", 1) }
        }
        if (last.isNotEmpty() && last != "blend" && last != "straight" && last in weights && weights.size > 1) weights.remove(last)
        val names = weights.keys.toMutableList()
        var sd = seed
        while (names.isNotEmpty()) {
            val total = names.sumOf { weights.getValue(it) }
            var x = rng(sd++) * total
            var pick = names.last()
            for (k in names) { x -= weights.getValue(k); if (x < 0) { pick = k; break } }
            make.getValue(pick)()?.let { return it }
            names.remove(pick)
        }
        return straight(a, b, after, fade)
    }
}
