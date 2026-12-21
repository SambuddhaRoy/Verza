package com.verza.playback

import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.verza.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One song into the next on the phone: Mix like a DJ, No silence between songs, and Fade between songs as
 * a real overlap. The next song plays on the other deck (a second player), started where the plan says
 * (Beats.dj, Beats.straight); everything the mix does to either song is a [MixProgram] its deck's sink runs
 * in that song's own time, so it lands on the beat whatever the device's latency. A blend is held on the
 * beat by nudging the speeds (never below a song's own). The session moves to the new deck as it starts.
 * The computer's renderer.js, "mixing like a DJ", is the same thing on two <audio> elements.
 */
@OptIn(UnstableApi::class)
class Mixer(
    private val scope: CoroutineScope,
    private val decks: Array<ExoPlayer>,
    private val sinks: Array<DeckSink>,
    private val songs: MixSongs,
    /** Which deck the session has. */
    private val active: () -> Int,
    /** Moves the session (and focus, and what counts as playing) to that deck. */
    private val swap: (Int) -> Unit,
    /** Mix like a DJ, No silence between songs, and the fade in seconds, as they are now. */
    private val dj: () -> Boolean,
    private val noSilence: () -> Boolean,
    private val fadeSeconds: () -> Int,
    /** Whether the deck playing should stop at the end of its song anyway (the sleep timer's "end of song"). */
    private val endPause: () -> Boolean,
    /**
     * How long a deck takes to be heard once told to play (seconds), at its own speed and stretched (the
     * speed change works on a buffer of its own), as last learnt; and to keep new ones.
     */
    private val leads: DoubleArray,
    private val learnt: (DoubleArray) -> Unit,
) {
    private class Mix(
        val plan: Beats.Plan, val a: Beats.Song?, val b: Beats.Song?,
        val from: Int, val to: Int, val nextIndex: Int, val nextId: String, val fromId: String,
        val up: Double,
    ) {
        var state = 0            // 0 getting the next song ready, 1 set to start, 2 playing
        var settleAt = 0.0       // in the old song's time
        var sum = 0.0
        var started = 0L
        var measured = false
        var worst = 0.0
        var nudged = 0L
    }

    private var mix: Mix? = null
    private var last = ""
    private var salt = (System.nanoTime() and 0xffffffffL)
    private var ramped = false
    // Asynchronous, so the moment the next song starts isn't held behind the UI's frames (a frame's sync
    // barrier holds every ordinary message): the old song stops at its sample whatever, so a late start
    // was heard as a gap.
    private val handler = androidx.core.os.HandlerCompat.createAsync(Looper.getMainLooper())
    private var loop: Job? = null
    private var glide: Job? = null

    fun start() {
        loop = scope.launch { while (isActive) { tick(); delay(if (mix?.state == 2) 50 else 150) } }
    }
    fun stopLoop() { loop?.cancel(); cancel("closing") }

    /** True while a mix is getting ready or playing: the service leaves the decks to it. */
    val busy get() = mix != null
    /** Something else changed the song (a skip, a pause, a seek): a mix stops where it is, one song left playing. */
    fun cancel(why: String) {
        val m = mix ?: return
        mix = null
        handler.removeCallbacksAndMessages(null)
        if (BuildConfig.DEBUG) Log.d(TAG, "mix off: $why")
        val other = decks[m.to].takeIf { m.state < 2 } ?: decks[m.from]
        runCatching { other.pause(); other.stop(); other.clearMediaItems() }
        if (m.state < 2) decks[m.from].pauseAtEndOfMediaItems = endPause()
        sinks.forEach { it.program(null) }
        for (d in decks) if (d.playbackParameters.speed != 1f) d.playbackParameters = PlaybackParameters(1f)
        ramped = false
    }

    private fun tick() {
        val m = mix
        if (m == null) { plan(); return }
        val a = decks[m.from]; val b = decks[m.to]
        when (m.state) {
            0 -> {
                // Still the song it was made for, and the same one after it?
                if (active() != m.from || a.currentMediaItem?.mediaId != m.fromId || nextOf(a)?.second != m.nextId || !a.playWhenReady) { cancel("the queue or the song changed"); return }
                rampUp(m)
                if (b.playbackState == Player.STATE_IDLE || b.playerError != null) { cancel("the next song wouldn't load"); return }
                if (b.playbackState != Player.STATE_READY) return
                if (secondsTo(m.plan.first, a) > 2.5) return
                arm(m)
            }
            1 -> {
                if (active() != m.from || a.currentMediaItem?.mediaId != m.fromId || !a.playWhenReady) { cancel("the song changed before the mix"); return }
                val left = secondsTo(m.plan.startAt, a) - leadOf(m)
                if (left < 0.6) {
                    handler.removeCallbacksAndMessages(null)
                    handler.postDelayed({ go(m) }, max(0L, ((left - 0.01) * 1000).toLong()))
                }
            }
            2 -> follow(m)
        }
    }

    private fun stretched(m: Mix) = m.plan.sync && m.up <= 1 && abs(m.plan.rate - 1) > 0.001
    private fun leadOf(m: Mix) = leads[if (stretched(m)) 1 else 0]

    /** Seconds until the old song reaches `t` (its own time), at its speed. */
    private fun secondsTo(t: Double, p: ExoPlayer) = (t - p.currentPosition / 1000.0) / p.playbackParameters.speed

    /** The song after the one this deck plays, as it would play it: its index and id. */
    private fun nextOf(p: ExoPlayer): Pair<Int, String>? {
        if (p.repeatMode == Player.REPEAT_MODE_ONE) return null
        val tl = p.currentTimeline
        if (tl.isEmpty) return null
        val n = tl.getNextWindowIndex(p.currentMediaItemIndex, p.repeatMode, p.shuffleModeEnabled)
        if (n == C.INDEX_UNSET || n == p.currentMediaItemIndex) return null
        return n to p.getMediaItemAt(n).mediaId
    }

    /** Asks for the songs playing and next to be looked at, when a mode needs them. */
    fun warm() {
        if (!dj() && !noSilence()) return
        val p = decks[active()]
        val cur = p.currentMediaItem
        val next = nextOf(p)?.let { (i, _) -> p.getMediaItemAt(i) }
        songs.keep(setOfNotNull(cur?.mediaId, next?.mediaId))
        for (item in listOfNotNull(cur, next)) item.localConfiguration?.uri?.let { songs.want(item.mediaId, it) }
    }

    private fun plan() {
        val fromDeck = active()
        val a = decks[fromDeck]
        // Not with the sleep timer stopping at the end of this song: there's no next to go into.
        if (!a.isPlaying || a.playbackState != Player.STATE_READY || endPause()) return unramp()
        val (nextIndex, nextId) = nextOf(a) ?: return unramp()
        val cur = a.currentMediaItem ?: return
        val dur = a.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0) ?: return
        val pos = a.currentPosition / 1000.0
        val after = pos + 0.5 * a.playbackParameters.speed
        val nextItem = a.getMediaItemAt(nextIndex)
        // An album played in order runs as it was made, its silences taken out only if asked.
        val album = !a.shuffleModeEnabled && nextIndex == a.currentMediaItemIndex + 1 &&
            !cur.mediaMetadata.albumTitle.isNullOrBlank() && cur.mediaMetadata.albumTitle == nextItem.mediaMetadata.albumTitle
        val sa = songs.result(cur.mediaId); val sb = songs.result(nextId)
        val fade = fadeSeconds().toDouble()
        // A DJ's way in if it's on and fits, else straight on with no silence if that's on, else the fade
        // alone over the ends of the two files (as for a song not looked at), else nothing: gapless.
        val p: Beats.Plan = (if (sa != null && sb != null && dj() && !album) Beats.dj(sa, sb, after, seed(cur.mediaId, nextId), last, fade, only = forced()) else null)
            ?: (if (sa != null && sb != null && noSilence()) Beats.straight(sa, sb, after, fade) else null)
            ?: (if (fade > 0 && forced() == null) min(fade, dur / 2).let { f ->
                Beats.Plan(move = "straight", kind = "straight", fade = f, startAt = dur - f, first = dur - f, cut = dur, end = dur + 0.05).takeIf { it.startAt >= after }
            } else null)
            ?: return unramp()
        // Close enough to get the next song ready on the other deck: twenty seconds out.
        if (secondsTo(p.first, a) > 20) return
        val up = if (p.sync && p.rate < 1) 1 / p.rate else 1.0
        val toDeck = 1 - fromDeck
        val b = decks[toDeck]
        val m = Mix(p, sa, sb, fromDeck, toDeck, nextIndex, nextId, cur.mediaId, up)
        // Both programs first: the next deck works through its first buffers as soon as it has the song,
        // paused, and a program handed over after that missed them.
        val (forA, forB, settle) = programs(m)
        b.stop()
        sinks[toDeck].program(forB)
        sinks[fromDeck].program(forA)
        m.settleAt = settle
        // The other deck gets the whole queue, as it is here, and waits on the next song at its spot.
        val items = (0 until a.mediaItemCount).map { a.getMediaItemAt(it) }
        b.setMediaItems(items, nextIndex, (p.from * 1000).toLong())
        b.repeatMode = a.repeatMode
        b.shuffleModeEnabled = a.shuffleModeEnabled
        if (a.shuffleModeEnabled) b.setShuffleOrder(shuffleOf(a))
        // Its speed now, not as it starts: what it loads while it waits is already worked at that speed.
        b.playbackParameters = PlaybackParameters(if (p.sync && up <= 1) p.rate.toFloat() else 1f)
        b.volume = a.volume
        b.playWhenReady = false
        b.prepare()
        mix = m
        if (BuildConfig.DEBUG) Log.d(TAG, "mix ready: ${p.move} ${p.kind} ${p.bars} bars, starts at ${"%.2f".format(p.startAt)} from ${"%.2f".format(p.from)}")
    }

    /** The order a shuffled deck plays its queue in, for the other deck to play it in too. */
    private fun shuffleOf(p: ExoPlayer): ShuffleOrder {
        val tl = p.currentTimeline
        val order = ArrayList<Int>()
        var i = tl.getFirstWindowIndex(true)
        while (i != C.INDEX_UNSET && order.size < tl.windowCount) { order.add(i); i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true) }
        return ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), SystemClock.elapsedRealtime())
    }

    /** Tests on a debug build can ask for one move: `run-as com.verza sh -c 'echo roll > files/mix-only'`. */
    private fun forced(): String? = if (!BuildConfig.DEBUG) null else runCatching { java.io.File(songs.filesDir, "mix-only").readText().trim().takeIf { it.isNotEmpty() } }.getOrNull()

    private fun seed(a: String, b: String): Long {
        var h = salt.toInt()
        for (ch in "$a>$b") h = (h xor ch.code) * 16777619
        return h.toLong() and 0xffffffffL
    }

    /**
     * A faster song to blend into: this one is brought up to its tempo over the eight seconds that end
     * three before it starts, rather than the next slowed (the computer found a slowed deck plays ahead of
     * where it says it is; the phone keeps the same rule).
     */
    private fun rampUp(m: Mix) {
        if (m.up <= 1) return
        val a = decks[m.from]
        val lead = (m.plan.startAt - a.currentPosition / 1000.0)
        val k = ((11 - lead) / 8).coerceIn(0.0, 1.0)
        val want = (1 + (m.up - 1) * k).toFloat()
        if (abs(a.playbackParameters.speed - want) > 0.002f || (k >= 1.0 && a.playbackParameters.speed != want)) a.playbackParameters = PlaybackParameters(want)
        ramped = true
    }
    private fun unramp() {
        if (!ramped) return
        ramped = false
        val a = decks[active()]
        if (a.playbackParameters.speed != 1f) a.playbackParameters = PlaybackParameters(1f)
    }

    /** Close now: both songs' programs to their decks, each in its own time. */
    private fun arm(m: Mix) {
        // The old deck stops at the end of its song rather than going on into the next on its own.
        decks[m.from].pauseAtEndOfMediaItems = true
        m.state = 1
        if (BuildConfig.DEBUG) Log.d(TAG, "armed at ${"%.3f".format(decks[m.from].currentPosition / 1000.0)} s of the old song, first at ${"%.3f".format(m.plan.first)}")
    }

    /** What the mix does to each song (in its own time), and when the old one is done. */
    private fun programs(m: Mix): Triple<MixProgram, MixProgram, Double> {
        val p = m.plan
        val (a, b) = m.a to m.b
        // Where the new song is when the old one is at `t`: on the beat for a blend, else just time on.
        fun inB(t: Double) = if (p.sync && a != null && b != null) Beats.inB(a, b, p, t) else p.from + (t - p.startAt)
        val cut = { t: Double -> Curve(listOf(Curve.Piece(t - 0.004, t, 1.0, 0.0))) }
        return when {
            p.sync -> {
                // Blended: the new song comes up under the old by the middle bar, its bass held back; on
                // that bar the basses swap. Then the old one thins out as it goes; or stops a beat before
                // the swap (cut); or is thrown into an echo a bar after (echo).
                val bE = inB(p.entry); val bS = inB(p.swap)
                val forB = MixProgram(
                    gain = Curve(listOf(Curve.Piece(bE, max(bE + 0.05, bS), 0.0, 1.0, Curve.Shape.IN))),
                    shelfDb = Curve(listOf(Curve.Piece(bS - 0.03, bS + 0.005, -30.0, 0.0))),
                )
                val shelfOut = Curve(listOf(Curve.Piece(p.swap - 0.03, p.swap + 0.005, 0.0, -30.0)))
                val forA = when (p.move) {
                    "cut" -> MixProgram(gain = cut(p.cut), shelfDb = shelfOut)
                    "echo" -> MixProgram(
                        gain = cut(p.cut), shelfDb = shelfOut,
                        shelfHz = Curve(listOf(Curve.Piece(p.swap + 0.005, max(p.swap + 0.05, p.cut), 200.0, 600.0, Curve.Shape.EXP))),
                        send = Curve(listOf(Curve.Piece(p.throwAt - 0.004, p.throwAt, 0.0, 1.0), Curve.Piece(p.cut - 0.004, p.cut, 1.0, 0.0))),
                        echoDelay = 0.75 * p.beat,
                    )
                    else -> MixProgram(
                        gain = Curve(listOf(Curve.Piece(p.swap, max(p.swap + 0.05, p.end), 1.0, 0.0, Curve.Shape.OUT))),
                        shelfDb = shelfOut,
                        shelfHz = Curve(listOf(Curve.Piece(p.swap + 0.005, max(p.swap + 0.05, p.end), 200.0, 900.0, Curve.Shape.EXP))),
                    )
                }
                Triple(forA, forB, if (p.move == "echo") p.cut + 3 else p.end)
            }
            p.move == "straight" && p.fade > 0 -> Triple(
                MixProgram(gain = Curve(listOf(Curve.Piece(p.startAt, p.cut, 1.0, 0.0, Curve.Shape.OUT)))),
                MixProgram(gain = Curve(listOf(Curve.Piece(p.from, p.from + (p.cut - p.startAt), 0.0, 1.0, Curve.Shape.IN)))),
                p.end,
            )
            else -> {
                val full = MixProgram(gain = Curve.flat(1.0))
                when (p.move) {
                    // A last chord, faded over the beat after the new song comes in.
                    "chord" -> Triple(MixProgram(gain = Curve(listOf(Curve.Piece(p.cut, max(p.cut + 0.05, p.end), 1.0, 0.0)))), full, p.end)
                    // The bar before the drop, its slices shorter and shorter, each from just before its beat;
                    // the bass swept away as it goes; the drop on the one.
                    "roll" -> Triple(MixProgram(
                        gain = cut(p.cut),
                        rolls = p.rolls.mapIndexed { k, r -> doubleArrayOf(r[0] - 0.003, if (k == p.rolls.lastIndex) r[1] + 0.01 else r[1] - 0.003, r[2]) },
                        hpHz = Curve(listOf(Curve.Piece(p.sweepFrom, p.sweepTo, 30.0, 1500.0, Curve.Shape.EXP))), hpFrom = p.sweepFrom, hpTo = p.sweepTo + 0.01,
                    ), full, p.end)
                    "spin" -> Triple(MixProgram(gain = cut(p.cut), spinAt = p.spinAt, spinLen = p.spinLen), full, p.end)
                    "echo" -> Triple(MixProgram(
                        gain = cut(p.cut),
                        send = Curve(listOf(Curve.Piece(p.throwAt - 0.004, p.throwAt, 0.0, 1.0), Curve.Piece(p.cut - 0.004, p.cut, 1.0, 0.0))),
                        echoDelay = 0.75 * p.beat,
                    ), full, p.cut + 3)
                    else -> Triple(MixProgram(gain = Curve(listOf(Curve.Piece(p.cut - 0.02, p.cut, 1.0, 0.0)))), full, p.end)   // straight on
                }
            }
        }
    }

    /** The new song started, as near to the moment as the clock allows, and the session moved to it. */
    private fun go(m: Mix) {
        if (mix !== m || m.state != 1) return
        val a = decks[m.from]; val b = decks[m.to]
        val left = secondsTo(m.plan.startAt, a) - leadOf(m)
        if (left > 0.004) { handler.postDelayed({ go(m) }, (left * 1000).toLong()); return }
        if (left < -0.25) { cancel("far too late to start"); return }
        b.play()
        m.state = 2
        m.started = SystemClock.elapsedRealtime()
        last = m.plan.move
        swap(m.to)
        if (BuildConfig.DEBUG) Log.d(TAG, "mix: ${m.plan.move}${if (m.plan.bars > 0) ", ${m.plan.bars} bars" else ""}, ${"%.1f".format(m.plan.bpm)}${if (m.plan.bpmIn > 0) " to " + "%.1f".format(m.plan.bpmIn) else ""} bpm")
    }

    /**
     * Keeps a blended song on the old one's beat: the new one nudged by up to 3%, closing a gap in about a
     * second, and by what the gap has added up to, which takes out a tempo the beats gave slightly wrong.
     * Only ever faster than its own speed: when that would take the new one below it, the old one goes up.
     * And learns how long a deck takes to be heard, from where the new song really started.
     */
    private fun follow(m: Mix) {
        val a = decks[m.from]; val b = decks[m.to]
        if (active() != m.to || !b.playWhenReady || b.currentMediaItem?.mediaId != m.nextId) { cancel("the new song was paused or changed"); return }
        val ta = a.currentPosition / 1000.0; val tb = b.currentPosition / 1000.0
        if (!m.measured && SystemClock.elapsedRealtime() - m.started > 400 && b.isPlaying) {
            m.measured = true
            // Behind by this much (seconds of the new song): it took that much longer to be heard.
            val err = (tb - m.plan.from) - (ta - m.plan.startAt) * b.playbackParameters.speed / a.playbackParameters.speed
            // Learnt slowly, and only from a start both songs were playing through: the old one stopped at its
            // end (a drop near it) leaves its clock still, and the new one looks far ahead of it.
            val k = if (stretched(m)) 1 else 0
            if (a.isPlaying && abs(err) < 0.15) { leads[k] = (leads[k] - err * 0.5).coerceIn(0.01, 0.3); learnt(leads) }
            if (BuildConfig.DEBUG) Log.d(TAG, "mix started ${(err * 1000).toInt()} ms out, lead now ${(leads[k] * 1000).toInt()} ms (${if (k == 1) "stretched" else "own speed"})")
        }
        if (a.playbackState == Player.STATE_ENDED || !a.playWhenReady || ta >= m.settleAt) { settle(m); return }
        val p = m.plan
        if (!p.sync || m.a == null || m.b == null) return
        val err = Beats.drift(m.a, m.b, p, ta, tb)
        if (SystemClock.elapsedRealtime() - m.started > 1500) m.worst = max(m.worst, abs(err))
        m.sum = (m.sum + err * 0.05).coerceIn(-0.1, 0.1)
        val c = (-err / 1.0 - m.sum / 3).coerceIn(-0.03, 0.03)
        var wantIn = (if (m.up > 1) 1.0 else p.rate) * (1 + c)
        var wantOut = m.up
        if (wantIn < 1) { wantOut = m.up / wantIn; wantIn = 1.0 }
        // Each speed change drains the deck's time stretch, which can be heard: only a change worth making,
        // and not more than a couple of times a second.
        val now = SystemClock.elapsedRealtime()
        if (now - m.nudged < 400) return
        val moveIn = abs(b.playbackParameters.speed - wantIn) > 0.0015
        val moveOut = abs(a.playbackParameters.speed - wantOut) > 0.0015
        if (moveIn) b.playbackParameters = PlaybackParameters(wantIn.toFloat())
        if (moveOut) a.playbackParameters = PlaybackParameters(wantOut.toFloat())
        if (moveIn || moveOut) m.nudged = now
    }

    /** The old song gone: its deck stopped, the new one's program off, its speed easing back to its own. */
    private fun settle(m: Mix) {
        mix = null
        val a = decks[m.from]; val b = decks[m.to]
        runCatching { a.pause(); a.stop(); a.clearMediaItems() }
        a.playbackParameters = PlaybackParameters(1f)
        sinks[m.from].program(null)
        sinks[m.to].program(null)
        ramped = false
        if (BuildConfig.DEBUG) Log.d(TAG, "mix done${if (m.plan.sync) ", within ${(m.worst * 1000).toInt()} ms" else ""}")
        glide?.cancel()
        glide = scope.launch {
            while (isActive) {
                val r = b.playbackParameters.speed
                if (active() != m.to || abs(r - 1f) <= 0.005f) { if (active() == m.to) b.playbackParameters = PlaybackParameters(1f); break }
                b.playbackParameters = PlaybackParameters(r + if (r < 1f) 0.005f else -0.005f)
                delay(500)
            }
        }
    }

    private companion object { const val TAG = "VerzaMix" }
}
