package com.verza.ui.random

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random as Chance

internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

/** A spring stepped by hand, so it can be kicked. */
internal class Spring(var x: Float, private val k: Float, private val c: Float) {
    var to = x
    var v = 0f
    fun step(s: Float) { val n = max(1, kotlin.math.ceil(s / 0.004f).toInt()); val h = s / n; repeat(n) { v += ((to - x) * k - v * c) * h; x += v * h } }
    fun set(value: Float) { x = value; to = value; v = 0f }
    val moving get() = abs(v) > 0.002f || abs(to - x) > 0.0005f
}

/** A clock of its own for a page's show: it runs only while the page is drawn, so a roll left halfway goes on when it's come back to. */
internal open class Clock {
    /** Milliseconds. */
    var t = 0f
    private class Tween(val at: Float, val ms: Float, val f: (Float) -> Unit, val done: () -> Unit)
    private val tweens = ArrayList<Tween>()
    private val waits = ArrayList<Pair<Float, () -> Unit>>()
    private val eachs = ArrayList<Pair<(Float) -> Boolean, () -> Unit>>()

    fun play(ms: Float, f: (Float) -> Unit) { tweens += Tween(t, ms, f) {} }
    suspend fun tween(ms: Float, f: (Float) -> Unit) = suspendCancellableCoroutine { c -> tweens += Tween(t, ms, f) { c.resume(Unit) } }
    suspend fun wait(ms: Float) = suspendCancellableCoroutine { c -> waits += (t + ms) to { c.resume(Unit) } }
    /** Every frame, given its seconds, until it says it's done. */
    suspend fun each(f: (Float) -> Boolean) = suspendCancellableCoroutine { c -> eachs += f to { c.resume(Unit) } }
    protected fun tick(ms: Float) {
        t += ms
        for (w in tweens.toList()) { val x = ((t - w.at) / w.ms).coerceIn(0f, 1f); w.f(x); if (x >= 1f) { tweens -= w; w.done() } }
        for (w in waits.toList()) if (t >= w.first) { waits -= w; w.second() }
        for (e in eachs.toList()) if (e.first(ms / 1000f)) { eachs -= e; e.second() }
    }
    val idle get() = tweens.isEmpty() && waits.isEmpty() && eachs.isEmpty()
}

/**
 * Glass's Random: a drop of glass lying on a wall of covers. Thrown, the wall tears past under it and it
 * bounces off the sides, stretching and wobbling, a genre's name in it after another; where it stops, that
 * genre's covers light up in a ripple. Then the wall slides up to be the page's header, and the drop
 * shrinks into its Play key. Everything here is in dp from the screen's top left.
 *
 * The wall is drawn as pictures, and only what glass does to it is a shader's: the bend, the colours
 * parting at its edge, the frost behind a name. Before Android 13 there are none, and the drop is a clear
 * disc with a rim.
 */
@Stable
internal class DropStage(private val haptic: (Int) -> Unit) : Clock() {
    /** Redraws what reads it. */
    var frame by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    /** The word in the drop, or none. */
    var word by mutableStateOf<String?>("Random")
    /** The songs' covers are on their way from the wall to the list: since when. */
    var opened by mutableStateOf(Float.NaN)

    var w = 390f; var h = 844f; var wide = false
    /** Where it lies at rest, and how big it is there. */
    var centre = Offset(195f, 367f); var size = 124f
    /** The Play key it turns into, as the page lays it out. */
    var key = Offset(320f, 290f)
    /** Where the wall's middle goes as the page's header, and where the header ends. */
    var hero = Offset(195f, 140f); var fade = 300f
    var scrolled = 0f

    val rows = arrayOfNulls<Bitmap>(10)
    val rowsIn = FloatArray(10)
    private var was: Bitmap? = null
    private var pick: Bitmap? = null

    private val r = Spring(1f, 150f, 11f); private val str = Spring(0f, 210f, 13f); private val w2 = Spring(0f, 260f, 9f); private val w3 = Spring(0f, 330f, 8f)
    private val lk = Spring(1f, 420f, 26f)
    private var dir = Offset(1f, 0f)
    private var wall = Offset(40.5f, 40f); private var wallWas = wall
    private var vel = Offset.Zero
    var pos = Offset.Unspecified
    private var k = 0f; private var frost = 1f; private var out = 0.42f; private var lit = 0.42f; private var wave = 0f; private var spark = 0f; private var stuck = false
    private var t1 = Offset(-999f, -999f); private var t2 = Offset(-999f, -999f)
    private var tint = floatArrayOf(0.97f, 0.53f, 0.65f); private var tintTo = tint
    private var lean = Offset.Zero
    var finger: Offset? = null
    var held = false

    val radius get() = size * max(0.05f, r.x)
    val wordScale get() = max(0.05f, r.x) * lk.x

    private val wakes = Channel<Unit>(Channel.CONFLATED)
    fun wake() { wakes.trySend(Unit) }
    suspend fun asleep() { wakes.receive() }

    private fun cell(c: Int, row: Int) = Offset(c + 0.5f, row + 0.5f - 0.5f * Math.floorMod(c, 2))
    private fun nearest(p: Offset): Offset {
        val c = floor(p.x).toInt()
        return listOf(c - 1, c, c + 1).flatMap { x -> val y = floor(p.y + 0.5f * Math.floorMod(x, 2)).toInt(); listOf(cell(x, y - 1), cell(x, y), cell(x, y + 1)) }.minBy { (it - p).getDistance() }
    }

    /** One frame, [ms] after the last. False once nothing moves. */
    fun step(ms: Float, live: Boolean, landed: Boolean): Boolean {
        tick(ms)
        val ds = min(ms / 1000f, 0.034f)
        if (pos == Offset.Unspecified) pos = centre
        for (i in rows.indices) if (rows[i] != null && rowsIn[i] < 1f) rowsIn[i] = min(1f, rowsIn[i] + ds * 3f)
        if (!landed && !busy) {
            if (live) wall += Offset(ds * 0.16f, ds * 0.07f)
            r.to = if (held) 0.93f else 1f
            val f = finger
            val pull = if (f == null) Offset.Zero else Offset(((f.x - centre.x) / size).coerceIn(-2f, 2f) * 9f, ((f.y - centre.y) / size).coerceIn(-2f, 2f) * 9f)
            val to = centre + pull + Offset(0f, if (live) sin(t / 1300f) * 4f else 0f)
            pos += (to - pos) * (1f - exp(-ds * 7f))
        }
        if (stuck) pos = key - Offset(0f, scrolled)
        // How fast it's going stretches the drop and blurs the wall.
        val moved = (wall - wallWas) * TILE
        wallWas = wall
        val sp = if (busy) moved.getDistance() else 0f
        vel = if (sp > 1f) Offset(moved.x * COS - moved.y * SIN, moved.x * SIN + moved.y * COS) * (0.8f * 0.0167f / max(ds, 0.004f)) else Offset.Zero
        if (sp > 6f && str.v > -2f) dir = Offset(moved.x * COS - moved.y * SIN, moved.x * SIN + moved.y * COS) / sp
        str.to = (sp * 0.0167f / max(ds, 0.004f) / 260f).coerceIn(0f, 0.3f)
        for (s in listOf(r, str, w2, w3, lk)) s.step(ds)
        spark *= exp(-ds * 5f)
        tint = FloatArray(3) { tint[it] + (tintTo[it] - tint[it]) * (1f - exp(-ds * 5f)) }
        val f = finger
        val l = if (f != null && live) Offset(((f.x - pos.x) / 320f).coerceIn(-1f, 1f), ((f.y - pos.y) / 320f).coerceIn(-1f, 1f)) else Offset.Zero
        lean += (l - lean) * (1f - exp(-ds * 7f))
        if (!opened.isNaN() && t - opened > 1500f) opened = Float.NaN
        frame++
        return busy || !landed || !idle || r.moving || str.moving || w2.moving || w3.moving || spark > 0.01f || rows.indices.any { rows[it] != null && rowsIn[it] < 1f }
    }

    /** A tap on the Play key: the glass answers. */
    fun wobble() { w2.v += 1.8f; spark = 0.8f; wake() }

    private fun say(name: String) { word = name; lk.x = 1.12f }
    private fun bump(x: Float, y: Float) { dir = Offset(x, y); str.v -= 5.5f; w3.v += 1.1f; spark = 0.9f; haptic(android.view.HapticFeedbackConstants.CLOCK_TICK) }

    /** Straight to [covers], without the show. */
    fun set(covers: Bitmap?, color: FloatArray) {
        pick = covers; was = null; t2 = cell(wall.x.roundToInt(), wall.y.roundToInt()); t1 = t2; wall = t2; wallWas = wall
        wave = 9999f; k = 1f; lit = 0.92f; out = 0.1f; frost = 0f; stuck = true; tint = color; tintTo = color; word = null; r.set(KEY / size); pos = key; frame++
    }

    /**
     * Thrown across the wall until [ready] has a pick, then slowing onto it. [names] go by in the drop.
     * [again]: from the Play key, back up to the middle first.
     */
    suspend fun throwIt(again: Boolean, names: List<String>, ready: () -> Boolean, land: () -> Triple<Bitmap?, String, FloatArray>?) {
        val from = pos
        var join = 1f
        stuck = false
        if (again) {
            word = null
            join = 0f
            r.to = 0.62f
            was = pick; t1 = t2; pick = null; t2 = Offset(-999f, -999f)
            play(420f) { x -> val e = if (x < 0.5f) 4 * x * x * x else 1 - (-2 * x + 2).pow(3) / 2; join = e; k = 1 - e; lit = mix(0.92f, 0.5f, e); out = mix(0.1f, 0.5f, e) }
        } else {
            play(150f) { x -> frost = 1 - x }
            play(300f) { x -> out = mix(0.42f, 0.6f, x); lit = out }
            r.to = 0.6f; r.v = -3f
        }
        wait(if (again) 160f else 60f)
        if (!again) word = null
        haptic(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        str.v = 9f
        val a = if (again) -0.5f + Chance.nextFloat() else -0.9f + Chance.nextFloat() * 0.5f
        val way = Offset(cos(a), sin(a)); val side = Offset(-way.y, way.x)
        val start = wall
        val room = Offset(w / 2 - size * 0.6f - 6f, min(190f, min(centre.y, h - centre.y) - size * 0.6f - 50f).coerceAtLeast(10f))
        var gone = 0f            // tiles
        var px = 0f; var py = 0f // how far through its bounces, sideways and up and down
        var lx = 0f; var ly = 0f; var sx = 0f; var sy = 0f; var shown = -1
        val nameFrom = if (again) 4f else 11f
        fun place(speaking: Boolean) {
            val at = centre + Offset(tri(px) * room.x, tri(py) * room.y * if (a < 0) -1 else 1)
            pos = Offset(mix(from.x, at.x, join), mix(from.y, at.y, join) - sin(join * PI.toFloat()) * 60f * (if (join < 1f) 1f else 0f))
            val x = tri(px); val y = tri(py)
            val gx = sign(x - lx); val gy = sign(y - ly)
            if (gone > 2f && speaking) { if (sx != 0f && gx != 0f && gx != sx) bump(1f, 0f); if (sy != 0f && gy != 0f && gy != sy) bump(0f, 1f) }
            if (gx != 0f) sx = gx; if (gy != 0f) sy = gy; lx = x; ly = y
            frost = max(if (again) 0f else frost.coerceAtMost(0.02f), smooth(nameFrom - 3f, nameFrom + 1f, gone))
            if (gone > nameFrom && speaking) { val n = (gone / 1.5f).toInt(); if (n != shown) { shown = n; say(names[n % names.size]); if (Build.VERSION.SDK_INT >= 34) haptic(android.view.HapticFeedbackConstants.SEGMENT_FREQUENT_TICK) } }
        }
        fun sway() = 2.2f * sin(2 * PI.toFloat() * gone / 30f)
        // Up to speed, on at it until there's a pick, then down onto it.
        tween(400f) { x -> gone = SPEED * 0.4f * (x * x * x - x * x * x * x / 2); px = gone * BX; py = gone * BY; wall = start + way * gone + side * sway(); place(true) }
        val least = gone + if (again) 0f else 3.3f
        each { s -> gone += SPEED * s; px = gone * BX; py = gone * BY; wall = start + way * gone + side * sway(); place(true); gone >= least && ready() }
        val got = land()
        val time = if (again) 1100f else 1900f
        val far = SPEED * time / 1000f / 1.8f
        val at = wall; val went = gone
        val target = nearest(at - side * sway() + way * far)
        val px0 = px; val py0 = py
        val px1 = ((px + far * BX) * 2).roundToInt() / 2f; val py1 = ((py + far * BY) * 2).roundToInt() / 2f
        val sway0 = side * sway()
        if (got != null) { pick = got.first; t2 = target; wave = 0.001f; lit = out }
        tween(time) { x ->
            val e = 1 - (1 - x).pow(1.8f)
            gone = went + far * e; px = mix(px0, px1, e); py = mix(py0, py1, e)
            wall = Offset(mix(at.x - sway0.x, target.x, e), mix(at.y - sway0.y, target.y, e)) + sway0 * (1 - e)
            place(x < 0.96f)
        }
        // It stops: the drop fills out and wobbles, and a ripple lights that genre's covers.
        wall = target; pos = centre; r.to = 1f; r.v = 5f; w2.v = 2.2f; w3.v = 1.6f; spark = 1f
        if (got == null) { say("Random"); val o = out; play(400f) { x -> out = mix(o, 0.42f, x); lit = out }; k = 0f; was = null; t1 = Offset(-999f, -999f); return }
        say(got.second); tintTo = got.third
        haptic(com.verza.ui.kit.ConfirmTick)
        val o = out
        tween(620f) { x -> wave = 1 + (1 - (1 - x).pow(3)) * hypot(w, h) * 0.62f; lit = 1f; out = mix(o, 0.12f, x) }
        wait(140f)
    }

    /** Lying there with the name in it, it opens into the page: the wall is its header, and the drop its Play key. */
    suspend fun open() {
        wave = 9999f
        opened = t
        word = null
        val a = pos
        r.to = KEY / size; r.v = 0f
        play(240f) { x -> frost = 1 - x }
        tween(760f) { x ->
            val e = 1 - exp(-7.5f * x) * (1 + 7.5f * x) * (1 - x)
            k = e; lit = mix(1f, 0.92f, e); pos = Offset(mix(a.x, key.x, e), mix(a.y, key.y, e) - sin(e * PI.toFloat()) * 40f)
        }
        stuck = true; w2.v = 1.4f; was = pick; t1 = t2
        wait(320f)
    }

    /** Where the wall has song [i]'s cover as the page opens. */
    fun spot(i: Int): Offset {
        val (x, y) = SPOTS.firstOrNull { (x, y) -> Math.floorMod(x * 3 + y * 2, 8) == i % 8 } ?: (0 to 0)
        val gx = x * TILE; val gy = (y + if (x % 2 != 0) 0.5f else 0f) * TILE
        return centre + Offset(gx * COS - gy * SIN, gx * SIN + gy * COS)
    }

    // ── drawing ──

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val src = Rect(); private val dst = RectF()

    /** The covers, each as see-through as it's dim: the shader (or the page behind) makes the rest of it. */
    private fun DrawScope.wall(empty: Color) = drawIntoCanvas { canvas ->
        val c = canvas.nativeCanvas
        val d = density
        val tile = mix(TILE, if (wide) 150f else 132f, k) * d
        val pan = Offset(mix(centre.x, hero.x, k), mix(centre.y, hero.y, k) - scrolled * 0.6f * k) * d
        c.save()
        c.translate(pan.x, pan.y)
        c.rotate(ROT * 180f / PI.toFloat())
        // The corners of the screen on the wall say which tiles show.
        var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (p in arrayOf(Offset.Zero, Offset(size.width, 0f), Offset(0f, size.height), Offset(size.width, size.height))) {
            val q = p - pan; val gx = (COS * q.x + SIN * q.y) / tile + wall.x; val gy = (-SIN * q.x + COS * q.y) / tile + wall.y
            x0 = min(x0, gx); x1 = max(x1, gx); y0 = min(y0, gy); y1 = max(y1, gy)
        }
        val reach = max(size.width, size.height)
        for (col in floor(x0).toInt()..floor(x1).toInt()) {
            val off = 0.5f * Math.floorMod(col, 2)
            for (row in floor(y0 + off).toInt()..floor(y1 + off).toInt()) {
                val left = (col - wall.x) * tile; val top = (row - off - wall.y) * tile
                // Off the screen at one of the turned box's corners.
                val mx = pan.x + (left + tile / 2) * COS - (top + tile / 2) * SIN; val my = pan.y + (left + tile / 2) * SIN + (top + tile / 2) * COS
                if (mx < -tile || my < -tile || mx > size.width + tile || my > size.height + tile || reach <= 0f) continue
                val at = cell(col, row)
                var i = Math.floorMod(col * 3 + row * 2, 8)
                val far = (at - t2).getDistance()
                val b: Bitmap?; var bright = out; var there = 1f
                if (far < 2.7f && pick != null) {
                    b = pick; i = Math.floorMod((at.x - t2.x).roundToInt() * 3 + floor(at.y - t2.y + 0.5f).toInt() * 2, 8)
                    bright = mix(out, lit, smooth(-24f, 24f, wave - far * TILE))
                } else if ((at - t1).getDistance() < 2.7f && was != null) {
                    b = was; i = Math.floorMod((at.x - t1.x).roundToInt() * 3 + floor(at.y - t1.y + 0.5f).toInt() * 2, 8); bright = lit
                } else { val g = (hash(col, row) * 9.99f).toInt(); b = rows[g]; there = rowsIn[g] }
                val m = tile * 0.045f
                dst.set(left + m, top + m, left + tile - m, top + tile - m)
                if (b == null || there < 1f) { paint.color = empty.toArgbInt(); paint.alpha = (255 * 0.5f * bright).toInt(); c.drawRoundRect(dst, tile * 0.09f, tile * 0.09f, paint) }
                if (b != null) { paint.alpha = (255 * bright * there).toInt(); val s = b.height; src.set(i * s, 0, (i + 1) * s, s); c.drawBitmap(b, src, dst, paint) }
            }
        }
        c.restore()
    }

    fun DrawScope.draw(layers: List<GraphicsLayer>, canvas: Color, empty: Color, light: Boolean) {
        val d = density
        // Here too: with animations off, or everything still, nothing steps.
        if (pos == Offset.Unspecified) pos = centre
        if (stuck) pos = key - Offset(0f, scrolled)
        if (scrolled > fade + 80f && stuck) return
        val whole = IntSize(size.width.roundToInt(), size.height.roundToInt())
        val (tiles, lens, glass) = layers
        // Given the scope itself, a layer asks it for its density, which asks the layer.
        val plain = androidx.compose.ui.unit.Density(d, fontScale)
        tiles.record(plain, layoutDirection, whole) { wall(empty) }
        if (Build.VERSION.SDK_INT < 33) {
            // No shaders: the wall fading into the page, and a clear disc with a rim.
            if (k < 1f) drawRect(canvas, alpha = 1f - k)
            drawLayer(tiles)
            if (k > 0f) {
                if (wide) {
                    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(0.5f to canvas.copy(alpha = 0f), 1f to canvas, startX = 0f, endX = fade * d), alpha = k)
                    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to canvas.copy(alpha = 0f), 1f to canvas.copy(alpha = 0.93f), startY = (key.y - 206f) * d, endY = (key.y - 96f) * d), alpha = k)
                }
                else drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0.3f to canvas.copy(alpha = 0f), 1f to canvas, startY = 0f, endY = (fade - scrolled) * d), alpha = k)
            }
            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to canvas.copy(alpha = 0.86f), 1f to canvas.copy(alpha = 0f), startY = 18 * d, endY = 100 * d))
            val c = pos * d; val rad = radius * d
            drawCircle(canvas, rad, c, alpha = mix(0.45f, 0.8f, frost))
            drawCircle(Color(tint[0], tint[1], tint[2]), rad, c, alpha = 0.16f)
            drawCircle(if (light) Color.Black else Color.White, rad - d, c, alpha = 0.35f + 0.4f * spark, style = Stroke(1.5f * d))
            return
        }
        lens.renderEffect = bend(d, canvas, light).asComposeRenderEffect()
        lens.record(plain, layoutDirection, whole) { drawLayer(tiles) }
        drawLayer(lens)
        // What lies on the lens (the frost behind a name, the light at its rim) only needs a square round it.
        val half = (radius * 1.4f * d).roundToInt()
        val corner = IntOffset((pos.x * d).roundToInt() - half, (pos.y * d).roundToInt() - half)
        glass.renderEffect = shine(d, half.toFloat(), pos * d - Offset(corner.x.toFloat(), corner.y.toFloat()), canvas, light).asComposeRenderEffect()
        glass.record(plain, layoutDirection, IntSize(half * 2, half * 2)) { translate(-corner.x.toFloat(), -corner.y.toFloat()) { drawLayer(tiles) } }
        glass.topLeft = corner
        drawLayer(glass)
    }

    private var bender: Any? = null
    private var shiner: Any? = null

    @RequiresApi(33)
    private fun shape(s: RuntimeShader, d: Float, light: Boolean) {
        s.setFloatUniform("uD", d); s.setFloatUniform("uR", radius)
        s.setFloatUniform("uStr", str.x.coerceIn(-0.3f, 0.4f)); s.setFloatUniform("uW2", w2.x); s.setFloatUniform("uW3", w3.x); s.setFloatUniform("uTime", t / 1000f % 600f)
        s.setFloatUniform("uDir", dir.x, dir.y); s.setFloatUniform("uLean", lean.x, lean.y); s.setFloatUniform("uLight", if (light) 1f else 0f)
    }

    @RequiresApi(33)
    private fun bend(d: Float, canvas: Color, light: Boolean): RenderEffect {
        val s = bender as? RuntimeShader ?: RuntimeShader(BEND).also { bender = it }
        shape(s, d, light)
        s.setFloatUniform("uName", key.y - 116f); s.setFloatUniform("uC", pos.x, pos.y); s.setFloatUniform("uVel", vel.x, vel.y)
        s.setFloatUniform("uWave", if (wave > 5000f) 0f else wave)
        s.setFloatUniform("uFadeY", if (wide) 0f else k); s.setFloatUniform("uFadeX", if (wide) k else 0f); s.setFloatUniform("uFX", (if (wide) fade else fade - scrolled).coerceAtLeast(1f))
        s.setFloatUniform("uCanvas", canvas.red, canvas.green, canvas.blue)
        return RenderEffect.createRuntimeShaderEffect(s, "content")
    }

    @RequiresApi(33)
    private fun shine(d: Float, half: Float, middle: Offset, canvas: Color, light: Boolean): RenderEffect {
        val s = shiner as? RuntimeShader ?: RuntimeShader(SHINE).also { shiner = it }
        shape(s, d, light)
        s.setFloatUniform("uC", middle.x / d, middle.y / d); s.setFloatUniform("uFrost", frost); s.setFloatUniform("uPlay", k); s.setFloatUniform("uSpark", spark)
        s.setFloatUniform("uTint", tint[0], tint[1], tint[2])
        val top = RenderEffect.createRuntimeShaderEffect(s, "content")
        // A blur costs what it covers, and only a name needs it.
        return if (frost < 0.01f) top else RenderEffect.createChainEffect(top, RenderEffect.createBlurEffect(22f * d, 22f * d, Shader.TileMode.CLAMP))
    }

    companion object {
        const val TILE = 112f
        const val KEY = 38f
        private const val ROT = -0.21f
        private val COS = cos(ROT); private val SIN = sin(ROT)
        /** Tiles a second at full tilt, and bounces a tile. */
        private const val SPEED = 22f; private const val BX = 0.0833f; private const val BY = 0.05f
        private val SPOTS = listOf(0 to 0, 0 to 1, 0 to -1, 1 to 0, -1 to 0, 1 to 1, -1 to -1, 1 to -1, -1 to 1, 0 to 2, 0 to -2, 2 to 0, -2 to 0)
        private fun tri(x: Float): Float { val u = x - floor(x); return if (u < 0.25f) u * 4 else if (u < 0.75f) 2 - u * 4 else u * 4 - 4 }
        private fun hash(c: Int, r: Int): Float { val v = sin(c * 127.1 + r * 311.7) * 43758.5453; return (v - floor(v)).toFloat() }
        private fun Color.toArgbInt() = android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

        // The drop's outline: stretched along the way it goes (uDir, uStr), and wobbling by two and by
        // three (uW2, uW3). inside() is 0 at its middle and 1 at its rim.
        private const val SHAPE = """
uniform shader content;
uniform float uD; uniform float2 uC; uniform float uR; uniform float uStr; uniform float uW2; uniform float uW3; uniform float uTime; uniform float2 uDir; uniform float2 uLean; uniform float uLight;
float2 squash(float2 d) { float al = dot(d, uDir); return (uDir * al / (1.0 + uStr) + (d - uDir * al) * (1.0 + uStr * 0.55)) / uR; }
float inside(float2 q) { float an = atan(q.y, q.x + 0.00001); return length(q) / (1.0 + uW2 * cos(2.0 * an) + uW3 * cos(3.0 * an + uTime * 3.0)); }
"""

        /** The wall round the drop, blurred along its way as it goes, and bent through it. */
        private const val BEND = SHAPE + """
uniform float2 uVel; uniform float uName; uniform float uWave; uniform float uFadeY; uniform float uFadeX; uniform float uFX; uniform float3 uCanvas;
float4 at(float2 p) { return float4(content.eval(p * uD)); }
float3 plain(float4 t) { return uCanvas * (1.0 - t.a) + t.rgb; }
float3 bright(float4 t) { float3 c = t.rgb / max(t.a, 0.01); return mix(uCanvas, c, smoothstep(0.0, 0.09, t.a) * mix(t.a, 1.0, 0.85)); }
float dither(float2 co) { return fract(52.9829189 * fract(dot(co, float2(0.06711056, 0.00583715)))); }
half4 main(float2 co) {
    float2 p = co / uD; float2 d = p - uC; float dl = length(d);
    bool fast = dot(uVel, uVel) > 4.0;
    float j = fast ? dither(co) : 0.0;
    float2 o = p;
    if (uWave > 0.0) { float wv = (dl - uWave) / 70.0; o -= d / (dl + 0.001) * exp(-wv * wv) * 26.0 * smoothstep(900.0, 60.0, uWave); }
    float3 bg = float3(0.0);
    if (fast) { for (int i = 0; i < 6; i++) { bg += plain(at(o + uVel * ((float(i) + j) / 6.0 - 0.5))); } bg /= 6.0; } else { bg = plain(at(o)); }
    if (uWave > 0.0) { float wv = (dl - uWave) / 26.0; bg += exp(-wv * wv) * 0.16 * smoothstep(620.0, 60.0, uWave); }
    float keep = (1.0 - uFadeY * smoothstep(uFX * 0.3, uFX, p.y)) * (1.0 - uFadeX * smoothstep(uFX * 0.52, uFX, p.x));
    keep *= 1.0 - uFadeX * 0.93 * smoothstep(uName - 90.0, uName + 20.0, p.y);
    bg = mix(bg, uCanvas, 0.86 * smoothstep(100.0, 18.0, p.y));
    float below = max(0.0, length(d - float2(0.0, uR * 0.2)) - uR * 0.86) / (uR * 0.3);
    bg *= 1.0 - exp(-below * below) * mix(0.62, 0.2, uLight);
    float2 q = squash(d);
    float r = inside(q);
    float aa = 0.6 / uR;
    float in_ = smoothstep(1.0 + aa, 1.0 - aa, r);
    float4 page = float4(bg * keep, keep);
    if (in_ <= 0.0) return half4(page);
    float rr = min(r, 0.999); float z = sqrt(1.0 - rr * rr);
    float2 u = q / max(0.001, length(q));
    float bend = pow(1.0 - z, 1.45) * uR * 1.22;
    float2 s0 = uC + d * mix(1.0, 0.74, z) + uLean * z * uR * 0.16;
    float3 g = float3(0.0);
    if (fast) { for (int i = 0; i < 6; i++) { g += bright(at(s0 - u * bend + uVel * ((float(i) + j) / 6.0 - 0.5))); } g /= 6.0; }
    else if (uR > 60.0) { g = float3(bright(at(s0 - u * bend * 0.93)).r, bright(at(s0 - u * bend)).g, bright(at(s0 - u * bend * 1.07)).b); }
    else { g = bright(at(s0 - u * bend)); }
    return half4(mix(page, float4(clamp(g, 0.0, 1.0), 1.0), in_));
}
"""

        /** On the lens: the frost behind a name, the dark under the Play key's symbol, its rim and its light. */
        private const val SHINE = SHAPE + """
uniform float uFrost; uniform float uPlay; uniform float uSpark; uniform float3 uTint;
half4 main(float2 co) {
    float2 q = squash(co / uD - uC);
    float r = inside(q);
    float aa = 0.6 / uR;
    float in_ = smoothstep(1.0 + aa, 1.0 - aa, r);
    if (in_ <= 0.0) return half4(0.0);
    float rr = min(r, 0.999);
    float2 u = q / max(0.001, length(q));
    float4 c = float4(0.0);
    if (uFrost > 0.0) {
        float4 t = float4(content.eval(co));
        float3 m = t.rgb / max(t.a, 0.02) * 0.85;
        m = mix(m * 0.6 + uTint * 0.09, mix(m, float3(1.0), 0.6), uLight);
        float f = uFrost * smoothstep(0.94, 0.55, rr);
        c = float4(clamp(m, 0.0, 1.0) * f, f);
    }
    float k = uPlay * 0.75 * smoothstep(1.0, 0.3, rr);
    c = float4(c.rgb * (1.0 - 0.55 * k) + uTint * 0.1 * k, 1.0 - (1.0 - c.a) * (1.0 - 0.55 * k));
    float edge = 0.5 * smoothstep(0.74, 0.97, rr) * (1.0 - 0.6 * uLight);
    c = float4(c.rgb * (1.0 - edge), 1.0 - (1.0 - c.a) * (1.0 - edge));
    float2 L = normalize(float2(-0.55, -0.84) + uLean * 0.6);
    float up = max(dot(u, L), 0.0); float dn = max(dot(u, -L), 0.0);
    float3 h = float3(0.0);
    h += smoothstep(0.13, 0.0, abs(rr - 0.83)) * pow(up, 7.0) * 0.85;
    h += smoothstep(0.09, 0.0, abs(rr - 0.9)) * pow(dn, 4.0) * (0.35 * mix(float3(1.0), uTint, 0.55) + 0.1);
    h += pow(rr, 16.0) * (0.18 + 0.62 * up + 0.34 * dn + uSpark * 0.5);
    float2 sp = q - L * 0.55; h += exp(-dot(sp, sp) * 70.0) * 0.28;
    h = clamp(h, 0.0, 1.0);
    float a = max(h.r, max(h.g, h.b));
    c = float4(c.rgb * (1.0 - a) + h, c.a + a * (1.0 - c.a));
    return half4(c * in_);
}
"""
    }
}
