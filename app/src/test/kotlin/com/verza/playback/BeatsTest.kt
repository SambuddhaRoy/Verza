package com.verza.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** The computer's test-beats.cjs, on the same drum tracks: Beats.kt finds what beats.js finds. */
class BeatsTest {
    private val rate = 22050

    /** A drum track: kick on 1 and 3, snare on 2 and 4, hats on the eighths, a chord changing each bar. */
    private fun song(bpm: Double, seconds: Double, lead: Double = 0.0, fade: Double = 0.0, stopAt: Double = 0.0, seed: Long = 1): FloatArray {
        val x = FloatArray((rate * seconds).roundToInt())
        var r = seed
        fun noise(): Double { r = (r * 1103515245 + 12345) and 0x7fffffff; return r / 1073741823.0 - 1 }
        val beat = 60 / bpm; val last = if (stopAt > 0) stopAt else seconds - 0.5
        fun hit(at: Double, len: Double, f: (Double) -> Double) {
            val a = (at * rate).roundToInt()
            var i = 0
            while (i < len * rate && a + i < x.size) { x[a + i] = (x[a + i] + f(i.toDouble() / rate)).toFloat(); i++ }
        }
        val chords = listOf(doubleArrayOf(220.0, 277.0, 330.0), doubleArrayOf(196.0, 247.0, 294.0), doubleArrayOf(175.0, 220.0, 262.0), doubleArrayOf(247.0, 311.0, 370.0))
        var k = 0
        while (lead + k * beat < last) {
            val t = lead + k * beat
            if (k % 4 == 0 || k % 4 == 2) hit(t, 0.3) { s -> 0.9 * sin(2 * PI * 55 * s) * exp(-s / 0.12) }
            else { var p = 0.0; hit(t, 0.2) { val n = noise(); val v = n - p; p = n; 0.5 * v } }
            for (h in doubleArrayOf(0.0, beat / 2)) { var p = 0.0; hit(t + h, 0.05) { s -> val n = noise(); val v = n - p; p = n; 0.15 * v * exp(-s / 0.02) } }
            if (k % 4 == 0) {
                val c = chords[(k / 4) % 4]
                hit(t, minOf(4 * beat, last - t)) { s -> c.sumOf { f -> 0.06 * sin(2 * PI * f * s) } }
            }
            k++
        }
        if (fade > 0) {
            val from = ((seconds - fade) * rate).roundToInt()
            for (i in from until x.size) x[i] *= maxOf(0f, (x.size - i).toFloat() / (x.size - from))
        }
        return x
    }
    private fun near(a: Double, b: Double, tol: Double, what: String) = assertTrue("$what: $a is not within $tol of $b", abs(a - b) <= tol)
    private fun onBar(t: Double, what: String) = near(((t + 1) % 2) - 1, 0.0, 0.03, what)

    private val a by lazy { Beats.analyse(song(120.0, 150.0, fade = 12.0), rate) }
    private val b by lazy { Beats.analyse(song(96.0, 100.0, lead = 3.0, stopAt = 95.0), rate) }
    private val c by lazy { Beats.analyse(song(117.0, 120.0, seed = 7), rate) }
    private val d by lazy { Beats.analyse(song(92.0, 90.0, seed = 3), rate) }
    private val f100 by lazy { Beats.analyse(song(100.0, 120.0, seed = 9), rate) }

    @Test fun findsTheTempoBeatsAndBars() {
        for (part in listOf(a.intro!!, a.outro!!)) {
            near(part.bpm, 120.0, 0.6, "tempo")
            assertTrue("a drum machine is steady", Beats.steady(part))
            for (t in part.beats.filter { it > 2 && it < a.endLoud - 2 }) near(((t + 0.25) % 0.5) - 0.25, 0.0, 0.02, "a beat on the beat")
            val bar = part.beats[part.downbeat]
            near(((bar + 1) % 2) - 1, 0.0, 0.03, "a bar starting on the kick and the chord")
        }
        near(a.start, 0.0, 0.1, "music from the start")
        assertTrue("loud until into the fade, not ${a.endLoud}", a.endLoud > 150 - 12 && a.endLoud < 150 - 1)
        assertTrue("heard for a while after", a.end > a.endLoud + 3)
        near(b.start, 3.0, 0.1, "music after the silence")
        near(b.intro!!.bpm, 96.0, 0.6, "tempo")
        near(b.endLoud, 95.0, 1.2, "loud until it stops")
        assertTrue("a quick end", b.end - b.endLoud < 4)
    }

    @Test fun blendsTwoThatFit() {
        val p = Beats.plan(a, c)!!
        assertEquals("fade", p.kind)
        assertEquals(8, p.bars)
        assertEquals(1.0, p.m, 0.0)
        near(p.rate, 120 / 117.0, 0.01, "the new song at the old one's tempo")
        onBar(p.entry, "it comes in on one of the old song's bars")
        near(p.end - p.entry, 16.0, 0.1, "for eight bars")
        near(p.swap - p.entry, 8.0, 0.1, "basses swap halfway")
        assertTrue("done by the first bar after it gets quiet", p.end <= a.endLoud + 2.1 && p.end >= a.endLoud - 0.1)
        near(p.startAt, p.entry - (p.entryIn - p.from) / p.rate, 1e-9, "started early enough to enter on time")
        val bp = p.copy(sync = true)
        val ta = p.entry + 3; val tb = p.entryIn + (ta - p.entry) * p.rate
        near(Beats.drift(a, c, bp, ta, tb), 0.0, 0.012, "together")
        near(Beats.drift(a, c, bp, ta, tb + 0.02), 0.02, 0.012, "twenty ms ahead")
        near(Beats.inB(a, c, bp, ta), tb, 0.012, "where the new one should be")
        assertNull(Beats.plan(a, c, after = a.endLoud))
        // A dead stop into 92: the new one on the next bar, none of the old song's last chord cut.
        val q = Beats.plan(b, d)!!
        assertEquals("hard", q.kind)
        assertEquals(0, q.bars)
        assertTrue("not before the old song has finished", q.entry >= b.endLoud - 0.05)
        // Too far to stretch, and no beat in noise.
        assertNull(Beats.plan(a, f100))
        val hiss = FloatArray(rate * 60)
        var s = 3L
        for (i in hiss.indices) { s = (s * 1103515245 + 12345) and 0x7fffffff; hiss[i] = ((s / 1073741823.0 - 1) * 0.3).toFloat() }
        val h = Beats.analyse(hiss, rate)
        assertTrue("no beat in noise", !Beats.steady(h.intro))
        assertNull(Beats.plan(a, h))
        assertEquals("straight", Beats.dj(h, a)!!.move)
    }

    @Test fun headsAndTailsAndStraightOn() {
        near(b.head, 3.0, 0.1, "heard from when it starts")
        near(a.head, 0.0, 0.1, "heard from the start")
        assertTrue("heard until near the end of the fade, not ${a.tail}", a.tail > a.endLoud && a.tail <= a.end && a.tail > 150 - 4)
        near(b.tail, 95.0, 0.6, "heard until it stops")
        val st = Beats.straight(b, a)!!
        near(st.startAt, b.tail, 1e-9, "straight in where the last one stops")
        assertTrue("from its first sound", st.from <= a.head && st.from >= a.head - 0.05)
        assertEquals(b.tail - 3, Beats.straight(b, a, fade = 3.0)!!.startAt, 1e-9)
        assertTrue("a moment before the end of the file", Beats.straight(a, b)!!.startAt <= a.duration - 0.12)
        assertNull(Beats.straight(b, a, after = b.tail + 1))
    }

    @Test fun theMoves() {
        val blend = Beats.dj(a, c, only = "blend")!!
        assertTrue(blend.sync && blend.bars == 8)
        val cut = Beats.dj(a, c, only = "cut")!!
        near(cut.cut, cut.swap - 0.5, 0.01, "the old song stops a beat before the basses swap")
        val echoed = Beats.dj(a, c, only = "echo")!!
        near(echoed.cut, echoed.swap + 2, 0.02, "thrown into an echo a bar after")
        near(echoed.throwAt, echoed.cut - 0.5, 0.01, "on its last beat")
        val roll = Beats.dj(a, c, only = "roll")!!
        assertTrue(!roll.sync && roll.rate == 1.0)
        onBar(roll.entry, "the new song drops on a bar")
        assertTrue("before the fade", roll.entry <= a.endLoud)
        near(roll.startAt + (roll.entryIn - roll.from), roll.entry, 1e-9, "its first bar on the drop")
        assertEquals(4, roll.rolls.size)
        near(roll.rolls[0][0], roll.entry - 2, 0.02, "rolling the bar before")
        for (k in 1 until 4) near(roll.rolls[k][0], roll.rolls[k - 1][1], 1e-9, "one after another")
        near(roll.rolls[3][1], roll.entry, 1e-9, "up to the drop")
        doubleArrayOf(0.5, 0.25, 0.125, 0.0625).forEachIndexed { k, len -> near(roll.rolls[k][2], len, 0.01, "shorter and shorter") }
        assertNull("two that can blend aren't spun", Beats.dj(a, c, only = "spin"))
        assertNull("no roll without a deck that loops", Beats.dj(a, c, fx = false, only = "roll"))
        // Too far apart to blend: an echo or a spin, the next song in on its first bar.
        val ech = Beats.dj(a, f100, only = "echo")!!
        onBar(ech.cut, "thrown on a bar")
        near(ech.startAt + (ech.entryIn - ech.from), ech.cut, 1e-9, "the next one on the one")
        val spin = Beats.dj(a, f100, only = "spin")!!
        onBar(spin.spinAt, "spun back on a bar")
        near(spin.spinLen, 1.0, 0.01, "for two beats")
        near(spin.startAt + (spin.entryIn - spin.from), spin.spinAt + spin.spinLen, 1e-9, "the next one in as it stops")
        // A last chord rings out, the next song on the next bar, unstretched; after a dead stop, the next beat.
        val chord = Beats.dj(b, d)!!
        assertEquals("chord", chord.move)
        assertTrue(chord.rate == 1.0 && !chord.sync && chord.entry >= b.endLoud - 0.05)
        assertTrue("no silence after a dead stop, not ${chord.entry - b.tail}", chord.entry - b.tail < 60 / 96.0 + 0.05)
    }

    @Test fun varietyAndNeverTheSameTrickTwice() {
        fun picks(other: Beats.Song, last: String = "", fx: Boolean = true): Map<String, Int> {
            val n = HashMap<String, Int>()
            for (s in 1..300) { val m = Beats.dj(a, other, seed = s * 7919L, last = last, fx = fx)!!.move; n[m] = (n[m] ?: 0) + 1 }
            return n
        }
        val many = picks(c)
        for (m in listOf("blend", "cut", "echo", "roll")) assertTrue("$m sometimes: $many", (many[m] ?: 0) > 20)
        assertTrue("a blend most", many.getValue("blend") > many.getValue("cut"))
        assertNull("not a roll after a roll", picks(c, last = "roll")["roll"])
        val far = picks(f100)
        for (m in listOf("echo", "roll", "spin", "straight")) assertTrue("$m sometimes: $far", (far[m] ?: 0) > 10)
    }

    @Test fun theSameNumbersAsBeatsJs() {
        // mulberry32, as beats.js: rng(1), rng(2^32 - 1) and rng(123456789).
        near(Beats.rng(1), 0.6270739405881613, 1e-15, "rng(1)")
        near(Beats.rng(4294967295L), 0.8964226141106337, 1e-15, "rng(2^32-1)")
        near(Beats.rng(123456789), 0.2577907438389957, 1e-15, "rng(123456789)")
    }
}
