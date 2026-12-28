package com.verza.ui.random

import android.graphics.Bitmap
import android.graphics.PathMeasure
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.toPath
import com.materialkolor.hct.Hct
import com.verza.data.Song
import com.verza.data.artAt
import com.verza.data.random.Genre
import com.verza.graph
import com.verza.ui.kit.Cover
import com.verza.ui.kit.EaseOut
import com.verza.ui.kit.ListRow
import com.verza.ui.kit.LocalDockHeight
import com.verza.ui.kit.LocalShown
import com.verza.ui.kit.SongMenu
import com.verza.ui.kit.rememberStill
import com.verza.ui.look.ExpressiveLook
import com.verza.ui.look.Fonts
import com.verza.ui.look.MorphShape
import com.verza.ui.theme.LocalPalette
import com.verza.ui.theme.MediaTheme
import com.verza.ui.theme.Palette
import com.verza.ui.theme.Type
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Material's shapes a genre can have, by the names the list of genres gives them. */
private val SHAPES: Map<String, RoundedPolygon> by lazy {
    with(MaterialShapes) {
        mapOf(
            "Circle" to Circle, "Boom" to Boom, "Clover4Leaf" to Clover4Leaf, "SemiCircle" to SemiCircle, "Slanted" to Slanted, "Heart" to Heart, "Pill" to Pill,
            "SoftBoom" to SoftBoom, "Cookie12Sided" to Cookie12Sided, "Bun" to Bun, "Diamond" to Diamond, "Gem" to Gem, "Oval" to Oval, "Arch" to Arch,
            "ClamShell" to ClamShell, "Cookie9Sided" to Cookie9Sided, "Puffy" to Puffy, "Sunny" to Sunny, "Fan" to Fan, "PuffyDiamond" to PuffyDiamond,
            "Triangle" to Triangle, "Burst" to Burst, "Cookie6Sided" to Cookie6Sided, "Square" to Square, "Flower" to Flower, "Clover8Leaf" to Clover8Leaf,
            "Cookie7Sided" to Cookie7Sided, "SoftBurst" to SoftBurst, "VerySunny" to VerySunny, "PixelCircle" to PixelCircle, "Ghostish" to Ghostish,
            "Cookie4Sided" to Cookie4Sided, "Pentagon" to Pentagon,
        )
    }
}

/** The ones with a right way up: they rock where the others turn. */
private val Upright = setOf("Heart", "Gem", "Square", "Arch", "Fan", "Bun", "Ghostish", "SemiCircle", "Slanted", "ClamShell", "Triangle", "Pentagon", "PixelCircle")

private const val N = 180
private const val TAU = (2 * PI).toFloat()

/** How far each shape reaches from its middle, [N] ways round, near one on the whole. So any can spring into any. */
private val radials = HashMap<String, FloatArray>()
private fun radial(name: String): FloatArray = radials.getOrPut(name) {
    val path = (SHAPES[name] ?: MaterialShapes.Cookie9Sided).toPath(android.graphics.Path())
    val measure = PathMeasure(path, true)
    val at = FloatArray(2)
    val far = FloatArray(N)
    val steps = N * 12
    for (i in 0 until steps) {
        measure.getPosTan(measure.length * i / steps, at, null)
        val x = at[0] - 0.5f; val y = at[1] - 0.5f
        val k = Math.floorMod((atan2(y, x) / TAU * N).roundToInt(), N)
        far[k] = max(far[k], hypot(x, y) * 2)
    }
    for (i in 0 until N) if (far[i] == 0f) far[i] = far[(i + N - 1) % N]
    val mean = sqrt(far.fold(0f) { a, v -> a + v * v } / N)
    val k = min(1.18f, 1f / mean)
    FloatArray(N) { far[it] * k }
}

/** Material's expressive spatial spring, as an easing: past its end by a twelfth, and back. */
private val Bouncy = Easing { x -> if (x >= 1f) 1f else 1f - kotlin.math.exp(-7.2f * x) * (cos(9f * x) + 0.8f * sin(9f * x)) }

/** Everything of Expressive's Random that moves. In dp from the screen's top left. */
internal class ShapeStage(private val haptic: (Int) -> Unit) : Clock() {
    var frame by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    var word by mutableStateOf("Random")
    var opened by mutableStateOf(Float.NaN)
    var art by mutableStateOf<ImageBitmap?>(null)
    /** Whether its colour is set yet: the page's own at first. */
    var coloured = false

    var w = 390f; var h = 844f
    var centre = Offset(195f, 364f); var size = 136f
    /** Where the shape sits on the page it opens, and how big. */
    var hero = Offset(274f, 150f); var heroSize = 92f

    /** One with long arms sits smaller, clear of the name and the status bar. */
    private val fitted get() = heroSize * min(1f, 1.08f / radial(shape).max())
    private fun spring(x: Float, k: Float, z: Float) = Spring(x, k, 2 * z * sqrt(k))
    private val x = spring(195f, 260f, 0.78f); private val y = spring(364f, 260f, 0.78f); val r = spring(0f, 300f, 0.6f)
    val sx = spring(1f, 520f, 0.4f); val sy = spring(1f, 520f, 0.4f); private val rot = spring(0f, 170f, 0.55f); val l = spring(1f, 520f, 0.45f)
    private val hueX = spring(1f, 90f, 1f); private val hueY = spring(0f, 90f, 1f)
    private var chroma = 40f
    private val rad = radial("Cookie9Sided").copyOf(); private val radV = FloatArray(N); private var radTo = radial("Cookie9Sided")
    private var part = 1f; private var radFrom = rad
    var shape = "Cookie9Sided"; private set
    private var turn = 0f; private var idleFor = 0f; private var k = 0
    var artIn = 0f
    /** 0 the page as it stands, 1 all gone, for a reroll. */
    var leave = 0f
    /** The burst: the shape over the whole screen, before it's the header. */
    var burst = false
    private var placed = false

    fun form(name: String, part: Float = 1f) { shape = name; radTo = radial(name); this.part = part; radFrom = if (part < 1f) rad.copyOf() else rad }
    fun hue(h: Float, now: Boolean = false) { val a = h * PI.toFloat() / 180f; if (now) { hueX.set(cos(a)); hueY.set(sin(a)) } else { hueX.to = cos(a); hueY.to = sin(a) } }
    /** Only the hue goes round: the tone stays, so nothing flashes. */
    private val hue get() = atan2(hueY.x, hueX.x) * 180.0 / PI
    fun fill(tone: Double) = Color(Hct.from((hue + 360) % 360, chroma.toDouble(), tone).toInt())
    fun ink(tone: Double) = Color(Hct.from((hue + 360) % 360, 24.0, if (tone > 60) 14.0 else 99.0).toInt())
    fun colour(c: Color) { val h = Hct.fromInt(c.toArgb()); chroma = h.chroma.toFloat().coerceIn(30f, 56f); hue(h.hue.toFloat(), now = true); coloured = true }

    /** Everything where it lies at rest: the middle of the screen, or the page's header. */
    fun rest(landed: Boolean) {
        if (busy) return
        if (landed) { x.set(hero.x); y.set(hero.y); r.set(fitted) } else { x.to = centre.x; y.to = centre.y; r.to = size; if (!placed) { x.set(centre.x); y.set(centre.y) } }
        placed = true; frame++
    }

    fun step(ms: Float, landed: Boolean, held: Boolean) {
        tick(ms)
        val s = min(ms / 1000f, 0.05f)
        turn += s * if (busy) 0f else if (landed) 0.16f else 0.14f
        if (!landed && !busy && !held) {
            idleFor += ms
            if (idleFor > 2600f) { idleFor = 0f; form(Idle[++k % Idle.size]); sx.v = 1.1f; sy.v = -1.1f }
        }
        for (q in listOf(x, y, r, sx, sy, rot, l, hueX, hueY)) q.step(s)
        val n = max(1, ceil(s / 0.004f).toInt()); val dt = s / n
        repeat(n) { for (i in 0 until N) { val to = mix(radFrom[i], radTo[i], part); radV[i] += ((if (part < 1f) to else radTo[i]) - rad[i]) * 420f * dt - radV[i] * 20.5f * dt; rad[i] += radV[i] * dt } }
        frame++
    }

    private val path = Path()
    fun DrawScope.draw(up: Float, tone: Double, landed: Boolean) {
        frame
        val r = max(0f, r.x)
        if (r < 0.5f || y.x - up + r * 1.3f < 0f) return
        val a0 = rot.x + if (landed && shape in Upright) sin(turn * 2) * 0.07f else turn
        path.rewind()
        for (i in 0 until N) {
            val a = i * TAU / N + a0
            val px = (x.x + rad[i] * r * cos(a) * sx.x) * density; val py = (y.x - up + rad[i] * r * sin(a) * sy.x) * density
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        drawPath(path, fill(tone))
        val cover = art
        if (cover != null && artIn > 0f) clipPath(path) {
            val side = r * 2.5f * density
            drawImage(cover, dstOffset = IntOffset((x.x * density - side / 2).roundToInt(), ((y.x - up) * density - side / 2).roundToInt()), dstSize = IntSize(side.roundToInt(), side.roundToInt()), alpha = artIn)
        }
    }

    /** [landed] at once, with no show. */
    fun set(genre: Genre, cover: Bitmap?) {
        form(genre.shape); radTo.copyInto(rad); radV.fill(0f); hue(genre.hue.toFloat(), now = true); x.set(hero.x); y.set(hero.y); r.set(fitted); rot.set(0f); turn = 0f; l.set(1f)
        art = cover?.asImageBitmap(); artIn = 1f; leave = 0f; burst = false; placed = true; frame++
    }
    fun back() { word = "Random"; form("Cookie9Sided"); sx.to = 1f; sy.to = 1f; l.to = 1f }

    /** Another shape and another genre on every beat until [ready] has one, then slower, and slower, onto it. */
    suspend fun roll(again: Boolean, names: List<String>, ready: () -> Boolean, land: () -> Genre?): Boolean {
        sx.to = 1f; sy.to = 1f; l.to = 1f
        if (again) {
            play(300f) { leave = it }
            play(160f) { artIn = 1 - it }
            word = ""
            x.to = centre.x; y.to = centre.y; r.to = size
            wait(330f)
        }
        val beats = if (again) Again else Beats
        var i = 0
        suspend fun beat(ms: Float, last: Genre?) {
            form(last?.shape ?: Kinds[(i * 5 + k) % Kinds.size])
            if (last == null) rot.to += 0.5f + 0.25f * (i % 3) else rot.to = ((rot.to + turn) / TAU + 0.3f).roundToInt() * TAU - turn
            hue(last?.hue?.toFloat() ?: ((hue + 77) % 360).toFloat())
            word = last?.title ?: names[i % names.size]
            l.x = 0.72f; l.v = 2f
            val p = (0.05f + 0.1f * min(1f, i / beats.size.toFloat())) * if (i % 2 == 0) -1 else 1
            sx.v = p * 40; sy.v = -p * 40
            haptic(if (last != null) com.verza.ui.kit.ConfirmTick else android.view.HapticFeedbackConstants.CLOCK_TICK)
            i++
            wait(ms)
        }
        while (!ready()) beat(90f, null)
        val got = land()
        for ((n, ms) in beats.withIndex()) beat(ms, got.takeIf { n == beats.size - 1 })
        k += 3
        if (got == null) { back(); return false }
        // It bursts over the whole screen, and springs back as the page's header.
        r.v = 420f; wait(190f); r.to = size * 0.9f; wait(130f)
        val from = r.x; val far = hypot(max(centre.x, w - centre.x), max(centre.y, h - centre.y)) / rad.min().coerceAtLeast(0.45f) * 1.02f
        burst = true
        play(330f) { v -> l.set(1 + 0.22f * v * v) }
        tween(330f) { v -> r.set(mix(from, far, v.pow(2.6f))) }
        return true
    }

    /** On the page it opened: the cover springs in, cut to the genre's shape. */
    suspend fun open() {
        opened = t; burst = false; leave = 0f
        l.set(1f); r.set(0f); x.set(hero.x); y.set(hero.y); rot.set(-2.4f); turn = 0f; artIn = 0f
        wait(230f)
        r.to = fitted; rot.to = 0f
        play(220f) { artIn = it }
        wait(1100f)
    }

    /** Since it opened, 0 to 1 over [ms] after [delay]; 1 once it's all still. */
    fun since(delay: Float, ms: Float): Float { if (opened.isNaN()) return 1f; frame; return ((t - opened - delay) / ms).coerceIn(0f, 1f) }

    private companion object {
        val Idle = listOf("Cookie9Sided", "Clover4Leaf", "Sunny", "Cookie6Sided", "Flower", "Cookie12Sided", "SoftBurst")
        val Kinds = listOf("Cookie4Sided", "Burst", "Clover4Leaf", "Heart", "Sunny", "Gem", "Cookie12Sided", "Flower", "SoftBoom", "Square", "Puffy", "Cookie6Sided", "SoftBurst", "Clover8Leaf")
        val Beats = floatArrayOf(85f, 85f, 90f, 95f, 105f, 120f, 140f, 170f, 210f, 265f, 340f, 440f)
        val Again = floatArrayOf(90f, 100f, 120f, 155f, 205f, 280f)
    }
}

/** Expressive's Random: a shape that can't make up its mind, and the page it bursts into. */
@Composable
internal fun ShapePage(m: RandomModel) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    val still = rememberStill()
    val langs by m.langs.collectAsState()
    val s = remember { ShapeStage { view.performHapticFeedback(it) } }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val dock = LocalDockHeight.current
    val list = rememberLazyListState()
    val measurer = rememberTextMeasurer()
    val style = Type.Masthead.copy(fontFamily = if (Type.Masthead.fontFamily == Fonts.GoogleSansDisplay) Fonts.GoogleSansRound else Type.Masthead.fontFamily, fontWeight = FontWeight.Bold, letterSpacing = (-0.01).em)
    var landed by remember { mutableStateOf(m.landed) }
    var held by remember { mutableStateOf(false) }
    var root by remember { mutableStateOf(Offset.Zero) }
    val open = landed
    // The page wears the genre's own colours.
    val g = remember(open, p.dark) { open?.let { ExpressiveLook.forHue(it.genre.hue, p.dark, context) } }
    val tone = remember(p.accent) { Hct.fromInt(p.accent.toArgb()).tone }

    LaunchedEffect(p.accent) { if (landed == null && !s.busy) s.colour(p.accent) }
    LaunchedEffect(shown, still) {
        if (!shown || still) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            val ms = if (last == 0L) 16f else ((now - last) / 1e6f).coerceAtMost(100f)
            // On the page only the shape turns, slowly: half the frames do.
            if (last != 0L && ms < if (landed != null && !s.busy) 30f else 12f) return@withFrameNanos
            last = now
            s.step(ms, landed != null, held)
        }
    }

    fun roll() {
        if (s.busy) return
        held = false
        // The first song's cover comes with it: it's what the shape is cut from.
        val ready = scope.async { m.ready().await().getOrNull()?.let { r -> r to r.pick.songs.firstNotNullOfOrNull { it.art }?.let { u -> withTimeoutOrNull(2500) { m.picture(u, 640) } } } }
        s.busy = true
        scope.launch {
            val again = landed != null
            if (still) {
                val r = ready.await()
                if (r == null) toast(context, OFFLINE) else { m.land(r.first); landed = m.landed; list.requestScrollToItem(0); s.set(r.first.pick.genre, r.second) }
                s.busy = false
                return@launch
            }
            if (again) launch { list.animateScrollToItem(0) }
            val names = m.genres.filter { it.lang in langs.orEmpty() }.ifEmpty { m.genres }.shuffled().take(40).map { it.title }
            val ok = s.roll(again, names, ready = { if (again && s.leave >= 1f) landed = null; ready.isCompleted }) { ready.getCompleted()?.first?.pick?.genre }
            val r = ready.await()
            if (!ok || r == null) { landed = null; s.leave = 0f; s.colour(p.accent); s.busy = false; toast(context, OFFLINE); return@launch }
            m.land(r.first)
            s.art = r.second?.asImageBitmap()
            list.requestScrollToItem(0)
            landed = m.landed
            s.open()
            s.busy = false
            // Rows on the screen are done by now; ones scrolled to later just show.
            s.opened = Float.NaN
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { root = it.positionInRoot() }) {
        val w = maxWidth.value
        val h = maxHeight.value + top.value
        val wide = w >= 600f && (w > h || w >= 840f)
        val panel = min(w * 0.44f, 440f)
        val room = h - top.value - dock.value - 80f
        s.w = w; s.h = h
        s.size = min(136f, min(room * 0.46f, w * 0.36f))
        s.centre = Offset(w / 2, if (h > 700f) h * 0.431f else top.value + room / 2 + 8f)
        val head = if (wide) h else min(336f, h * 0.46f)
        // The cover stands between the status bar and the genre's name (at its biggest), however little room that is.
        val foot = if (wide) h - dock.value - 170f else head - 94f
        s.heroSize = min(if (wide) min(panel * 0.27f, h * 0.17f) else 92f, (foot - top.value) / 2.16f)
        val low = foot - s.heroSize * 1.08f
        s.hero = if (wide) Offset(panel - s.heroSize * 1.26f - 12f, min(low, max(top.value + s.heroSize * 1.15f + 4f, h * 0.24f))) else Offset(w - 24f - s.heroSize, low)
        val scrolled by remember(wide) { derivedStateOf { if (wide) 0f else if (list.firstVisibleItemIndex > 0) 9999f else with(density) { list.firstVisibleItemScrollOffset.toDp().value } } }
        LaunchedEffect(w, h) { landed?.takeIf { !s.busy }?.let { l -> s.set(l.genre, null); s.art = l.songs.firstNotNullOfOrNull { it.art }?.let { m.picture(it, 640) }?.asImageBitmap() }; s.rest(landed != null); if (still) s.r.set(s.r.to) }

        if (open != null && g != null) {
            val scheme = g.scheme!!
            Spacer(Modifier.full(top).drawBehind {
                s.frame
                val d = this.density
                drawRect(g.canvas, alpha = 1 - s.leave)
                val x = Bouncy.transform(s.since(0f, 620f))
                val up = if (wide) 0f else scrolled + s.leave * (head + 60f)
                val rect = if (wide) Rect(-s.leave * panel * 1.1f * d, 0f, mix(size.width, panel * d, x) - s.leave * panel * 1.1f * d, size.height)
                    else Rect(0f, -60f * d, size.width, (mix(h, head, x) - up) * d)
                if (rect.bottom > 0f) drawPath(Path().apply { val c = CornerRadius(48f * d); addRoundRect(RoundRect(rect, topRight = if (wide) c else CornerRadius.Zero, bottomRight = c, bottomLeft = if (wide) CornerRadius.Zero else c)) }, lerp(scheme.primary, scheme.primaryContainer, x.coerceIn(0f, 1f)))
            })
            MediaTheme(g) { Opened(m, open, s, list, style, wide, panel, head, top.value, w, root, onRoll = ::roll) }
        }
        Spacer(Modifier.full(top).drawBehind { with(s) { draw(if (landed != null) scrolled else 0f, tone, landed != null) } })
        if (open == null) {
            val word = s.word
            val fit = remember(word, s.size, style) { if (word.isEmpty()) null else with(density) { fit(word, measurer, density, style, s.size * 1.52f * this.density, 50.dp.toPx(), two = false) } }
            if (fit != null) Text(
                fit.text, style = style.copy(fontSize = with(density) { fit.px.toSp() }, lineHeight = with(density) { (fit.px * 1.15f).toSp() }), softWrap = false,
                color = remember(s.frame, tone) { s.ink(tone) },
                modifier = Modifier.layout { measurable, _ ->
                    val t = measurable.measure(Constraints())
                    layout(0, 0) { t.placeWithLayer(-t.width / 2, -t.height / 2) {
                        s.frame
                        translationX = s.centre.x * this.density; translationY = (s.centre.y - top.value) * this.density
                        scaleX = s.l.x * s.sx.x; scaleY = s.l.x * s.sy.x
                    } }
                }.semantics { if (s.busy) contentDescription = "" },
            )
            if (!s.busy) {
                val source = remember { MutableInteractionSource() }
                val go by rememberUpdatedState(::roll)
                val hit = s.size * 1.04f
                Box(
                    Modifier.offset((s.centre.x - hit).dp, (s.centre.y - hit - top.value).dp).size((hit * 2).dp).clip(CircleShape)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                held = true; s.sx.to = 1.1f; s.sy.to = 0.86f; s.l.to = 0.93f; s.form("Circle", 0.35f)
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
                                if (held) { held = false; s.sx.to = 1f; s.sy.to = 1f; s.l.to = 1f; if (!s.busy) s.form("Cookie9Sided") }
                            }
                        }
                        .clickable(source, null, onClickLabel = "pick a genre") { go() }
                        .semantics { role = Role.Button; contentDescription = "Random" },
                )
                // Material's small button, with the 48 dp target it carries itself.
                FilledTonalButton(onClick = { m.choosing = true }, shapes = ButtonDefaults.shapes(), modifier = Modifier.align(Alignment.TopCenter).offset(y = (s.centre.y + s.size + if (h > 700f) 58f else 14f).dp - top)) {
                    Text(langsLabel(langs ?: listOf("English")), maxLines = 1, modifier = Modifier.semantics { contentDescription = "Languages: ${langsLabel(langs ?: listOf("English"))}" })
                }
            }
        }
    }
}

@Composable
private fun Opened(m: RandomModel, l: Landed, s: ShapeStage, list: LazyListState, style: TextStyle, wide: Boolean, panel: Float, head: Float, top: Float, w: Float, root: Offset, onRoll: () -> Unit) {
    val p = LocalPalette.current
    val scheme = p.scheme!!
    val context = LocalContext.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val now by context.graph.player.state.collectAsState()
    val from = now.from === l
    val dock = LocalDockHeight.current
    fun Modifier.gone() = graphicsLayer { s.frame; alpha = 1 - (s.leave * 2.2f).coerceAtMost(1f) }

    val header: @Composable () -> Unit = {
        val width = (if (wide) panel else w) - 48f
        val fit = remember(l, width, style) { with(density) { fit(l.genre.title, measurer, density, style, width.dp.toPx(), 50.dp.toPx(), two = false) } }
        val label = remember(l, s.size, style) { with(density) { fit(l.genre.title, measurer, density, style, s.size * 1.52f * this.density, 50.dp.toPx(), two = false) } }
        var at by remember { mutableStateOf(Offset.Zero) }
        Column(Modifier.fillMaxWidth().then(if (wide) Modifier.fillMaxHeight().padding(bottom = dock) else Modifier.height((head - top).dp)).padding(start = 24.dp, end = 24.dp, bottom = 18.dp).gone(), verticalArrangement = Arrangement.Bottom) {
            Text(
                fit.text, softWrap = false, color = scheme.onPrimaryContainer,
                style = style.copy(fontSize = with(density) { fit.px.toSp() }, lineHeight = with(density) { (fit.px * 1.15f).toSp() }),
                modifier = Modifier.onGloballyPositioned { at = it.positionInRoot() - root }.graphicsLayer {
                    val x = Bouncy.transform(s.since(0f, 560f))
                    val k = label.px / fit.px * 1.22f
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = (s.centre.x * this.density - size.width * k / 2 - at.x) * (1 - x)
                    translationY = ((s.centre.y - top) * this.density - size.height * k / 2 - at.y) * (1 - x)
                    scaleX = mix(k, 1f, x); scaleY = scaleX
                }.semantics { heading(); liveRegion = LiveRegionMode.Polite },
            )
            Text("An endless playlist, in ${l.genre.lang}", style = Type.RowSubtitle, color = scheme.onPrimaryContainer, modifier = Modifier.padding(top = 2.dp).graphicsLayer { alpha = s.since(360f, 260f) })
            if (wide) Actions(m, l, s, from && now.playing, from, panel, Modifier.padding(top = 20.dp), onRoll)
        }
    }
    val songs: @Composable (Modifier) -> Unit = { modifier ->
        LazyColumn(modifier, state = list, contentPadding = PaddingValues(top = if (wide) 8.dp else 0.dp, bottom = 16.dp + dock)) {
            if (!wide) {
                item(key = "head") { header() }
                item(key = "acts") { Actions(m, l, s, from && now.playing, from, w, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp).gone(), onRoll) }
            }
            itemsIndexed(l.songs, key = { i, it -> "$i${it.id}" }) { i, song ->
                if (i >= l.songs.size - 12) LaunchedEffect(l, l.songs.size) { m.moreSoon(l) }
                Box(Modifier.gone()) { SongRow(song, l.genre.shape, from && now.song?.id == song.id, i, s) { m.play(l, i) } }
            }
            item(key = "tail") { Text("More songs are added as you listen", style = Type.Small, color = p.inkMuted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp).gone()) }
        }
    }
    if (wide) Row(Modifier.fillMaxSize()) {
        Box(Modifier.width(panel.dp).fillMaxHeight()) { header() }
        songs(Modifier.weight(1f))
    } else songs(Modifier.fillMaxSize())
}

/** A standard button group: the one under the finger widens and the others make room. */
@Composable
private fun Actions(m: RandomModel, l: Landed, s: ShapeStage, playing: Boolean, from: Boolean, width: Float, modifier: Modifier, onRoll: () -> Unit) {
    val context = LocalContext.current
    val height = ButtonDefaults.MediumContainerHeight
    val roomy = width >= 400f
    val tick = com.verza.ui.kit.rememberTick()
    val sources = remember { List(3) { MutableInteractionSource() } }
    fun Modifier.arrive(i: Int) = graphicsLayer { val x = s.since(260f + i * 60f, 560f); val e = Bouncy.transform(x); alpha = (x * 4).coerceAtMost(1f); scaleX = mix(0.4f, 1f, e); scaleY = scaleX }
    val content: @Composable (ImageVector, String, Boolean) -> Unit = { icon, text, first ->
        if (roomy || first) { Icon(icon, null, Modifier.size(ButtonDefaults.MediumIconSize)); Spacer(Modifier.width(ButtonDefaults.MediumIconSpacing)) }
        Text(text, style = Type.Headline.copy(fontWeight = if (first) FontWeight.Bold else Type.Headline.fontWeight), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val pad = PaddingValues(horizontal = 10.dp)
    ButtonGroup(overflowIndicator = {}, modifier = modifier.fillMaxWidth()) {
        customItem({
            Button(onClick = { tick(); if (from) context.graph.player.toggle() else m.play(l, 0) }, shapes = ButtonDefaults.shapesFor(height), interactionSource = sources[0], contentPadding = pad,
                modifier = Modifier.weight(1.25f).animateWidth(sources[0]).heightIn(min = height).arrive(0)) { content(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", true) }
        }, {})
        customItem({
            FilledTonalButton(onClick = { tick(); m.save(l) { toast(context, it) } }, shapes = ButtonDefaults.shapesFor(height), interactionSource = sources[1], contentPadding = pad,
                modifier = Modifier.weight(1f).animateWidth(sources[1]).heightIn(min = height).arrive(1)) { content(if (l.saved) Icons.Rounded.Check else Icons.Rounded.Add, if (l.saved) "Saved" else if (l.saving) "Saving" else "Save", false) }
        }, {})
        customItem({
            FilledTonalButton(onClick = { if (!s.busy) { tick(); onRoll() } }, shapes = ButtonDefaults.shapesFor(height), interactionSource = sources[2], contentPadding = pad,
                modifier = Modifier.weight(1f).animateWidth(sources[2]).heightIn(min = height).arrive(2)) { content(Icons.Rounded.Casino, "Reroll", false) }
        }, {})
    }
}

private val RowCorner by lazy { RoundedPolygon.rectangle(width = 1f, height = 1f, rounding = CornerRounding(12f / 48f), centerX = 0.5f, centerY = 0.5f) }

/** A song. As the page opens its cover spins in as the genre's shape, and settles into a cover's own. */
@Composable
private fun SongRow(song: Song, shape: String, playing: Boolean, i: Int, s: ShapeStage, onClick: () -> Unit) {
    val morph = remember(shape) { Morph(SHAPES[shape] ?: MaterialShapes.Cookie9Sided, RowCorner) }
    ListRow(
        song.title, song.artist, onClick = onClick, modifier = Modifier.padding(horizontal = 20.dp), playing = playing, clipped = s.opened.isNaN(),
        words = Modifier.graphicsLayer { val x = if (i > 12) 1f else s.since(390f + i * 65f, 480f); alpha = (x * 2).coerceAtMost(1f); translationX = (1 - Bouncy.transform(x)) * 18.dp.toPx() },
        leading = {
            Cover(song.art?.let { artAt(it, 226) }, 48.dp, Modifier.padding(vertical = 6.dp).graphicsLayer {
                val raw = if (i > 12) 1f else s.since(330f + i * 65f, 900f)
                if (raw >= 1f) return@graphicsLayer
                val x = Bouncy.transform(raw)
                scaleX = (x / 0.55f).coerceAtMost(1f); scaleY = scaleX
                rotationZ = (if (i % 2 == 0) -70f else 70f) * (1 - x / 0.55f).coerceAtLeast(0f)
                this.shape = MorphShape(morph, ((x - 0.55f) / 0.45f).coerceIn(0f, 1f)); clip = true
            })
        },
        trailing = { SongMenu(song) },
    )
}
