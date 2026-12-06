package com.verza.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a deck's program does to its sound: deckfx.js's checks, and the volume curves. */
class DeckTest {
    private val rate = 48000

    /** Runs [x] (mono) through a program in buffers of 1024 frames, as a sink would hand them over. */
    private fun run(p: MixProgram, x: FloatArray): FloatArray {
        val fx = DeckFx(rate, 1, p)
        val out = x.copyOf()
        var f = 0
        while (f < out.size) {
            val n = minOf(1024, out.size - f)
            val buf = out.copyOfRange(f, f + n)
            fx.run(buf, n, f.toLong())
            buf.copyInto(out, f)
            f += n
        }
        return out
    }
    private fun clicks(seconds: Double, every: Double) = FloatArray((rate * seconds).toInt()).also { x -> var t = 0.0; while (t * rate < x.size) { x[(t * rate).toInt()] = 1f; t += every } }
    private fun heard(x: FloatArray) = x.indices.filter { x[it] > 0.5f }.map { Math.round(it * 1000.0 / rate) / 1000.0 }
    private val full = Curve.flat(1.0)

    @Test fun aRollRepeatsItsSliceOnTheBeat() {
        // A click every half second; from 1.0 s to 1.5 s, an eighth of a second over and over.
        val out = run(MixProgram(full, rolls = listOf(doubleArrayOf(1.0, 1.5, 0.125))), clicks(3.0, 0.5))
        assertEquals(listOf(0.0, 0.5, 1.0, 1.125, 1.25, 1.375, 1.5, 2.0, 2.5), heard(out))
    }

    @Test fun twoRollsOneAfterAnother() {
        val out = run(MixProgram(full, rolls = listOf(doubleArrayOf(1.0, 1.25, 0.25), doubleArrayOf(1.25, 1.5, 0.0625))), clicks(3.0, 0.5))
        assertEquals(listOf(0.0, 0.5, 1.0, 1.25, 2.0, 2.5), heard(out))
    }

    @Test fun aSpinGoesBackwardsAndStops() {
        // A ramp, so each sample says where it was read from.
        val ramp = FloatArray(rate * 3) { it.toFloat() / rate }
        val out = run(MixProgram(full, spinAt = 2.0, spinLen = 0.8, spinSpeed = 2.5), ramp)
        val at = { s: Double -> out[(rate * s).toInt()].toDouble() }
        assertEquals(2.0, at(2.0), 0.01)
        assertTrue("going back fast: ${at(2.1)}", at(2.1) < 1.8 && at(2.1) > 1.7)
        assertTrue("and quiet at the end: ${at(2.79)}", at(2.79) < 0.1)
    }

    @Test fun volumeCurvesAndAnEcho() {
        val c = Curve(listOf(Curve.Piece(1.0, 2.0, 0.0, 1.0, Curve.Shape.IN), Curve.Piece(3.0, 4.0, 1.0, 0.0, Curve.Shape.OUT)))
        assertEquals(0.0, c.value(0.5), 1e-9)
        assertEquals(Math.sin(Math.PI / 4), c.value(1.5), 1e-9)
        assertEquals(1.0, c.value(2.5), 1e-9)
        assertEquals(Math.cos(Math.PI / 4), c.value(3.5), 1e-9)
        assertEquals(0.0, c.value(5.0), 1e-9)
        // One tone burst thrown into the echo, the dry sound cut: it comes back a quarter second later.
        val x = FloatArray(rate * 2).also { for (i in 0 until rate / 10) it[i] = (0.5 * Math.sin(2 * Math.PI * 1000 * i / rate)).toFloat() }
        val p = MixProgram(Curve(listOf(Curve.Piece(0.1, 0.1001, 1.0, 0.0))), send = Curve(listOf(Curve.Piece(0.0, 0.0001, 0.0, 1.0), Curve.Piece(0.1, 0.1001, 1.0, 0.0))), echoDelay = 0.25)
        val out = run(p, x)
        fun level(a: Double, b: Double) = (Math.sqrt((rate * a).toInt().until((rate * b).toInt()).sumOf { out[it].toDouble() * out[it] } / (rate * (b - a))))
        assertTrue("the dry sound: ${level(0.02, 0.08)}", level(0.02, 0.08) > 0.3)
        assertTrue("nothing between: ${level(0.12, 0.24)}", level(0.12, 0.24) < 0.01)
        assertTrue("its echo: ${level(0.27, 0.33)}", level(0.27, 0.33) > 0.1)
        assertTrue("and the next, quieter: ${level(0.52, 0.58)} < ${level(0.27, 0.33)}", level(0.52, 0.58) < level(0.27, 0.33) && level(0.52, 0.58) > 0.02)
    }
}
