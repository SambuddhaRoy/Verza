package com.verza.ui.random

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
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
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.materialkolor.hct.Hct
import com.verza.data.Song
import com.verza.data.artAt
import com.verza.graph
import com.verza.ui.kit.Cover
import com.verza.ui.kit.ListRow
import com.verza.ui.kit.LocalDockHeight
import com.verza.ui.kit.LocalShown
import com.verza.ui.kit.SongMenu
import com.verza.ui.kit.Word
import com.verza.ui.kit.rememberStill
import com.verza.ui.theme.LocalPalette
import com.verza.ui.theme.Type
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

/** A genre's own colour, at the strength the glass shows it. */
private fun colourOf(hue: Int): FloatArray = Color(Hct.from(hue.toDouble(), 70.0, 66.0).toInt()).let { floatArrayOf(it.red, it.green, it.blue) }

/** Glass's Random: the drop over the wall, then the page it opens into. What moves is [DropStage]'s. */
@Composable
internal fun DropPage(m: RandomModel) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    val still = rememberStill()
    val langs by m.langs.collectAsState()
    val s = remember { DropStage { view.performHapticFeedback(it) } }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val dock = LocalDockHeight.current
    val list = rememberLazyListState()
    val measurer = rememberTextMeasurer()
    val name = Type.Title
    var landed by remember { mutableStateOf(m.landed) }
    var root by remember { mutableStateOf(Offset.Zero) }

    // The wall: ten genres of the languages picked, their covers from the list of genres, a row at a time.
    LaunchedEffect(langs, shown) {
        val l = langs ?: return@LaunchedEffect
        if (!shown || s.rows.all { it != null }) return@LaunchedEffect
        val some = m.genres.filter { it.covers.isNotEmpty() }.shuffled().sortedByDescending { it.lang in l }.take(s.rows.size)
        for ((i, g) in some.withIndex()) if (s.rows[i] == null) { s.rows[i] = m.strip(g.covers.shuffled().map { "$it=w192-h192" }, 192); s.wake(); if (still) { s.rowsIn[i] = 1f; s.frame++ } }
    }
    // Drawn only while it's on screen and something moves.
    LaunchedEffect(shown, still) {
        if (!shown || still) return@LaunchedEffect
        var last = 0L
        while (true) {
            val moving = withFrameNanos { now ->
                val ms = if (last == 0L) 16f else ((now - last) / 1e6f).coerceAtMost(100f)
                // Sixty a second is plenty on a display that offers twice that.
                if (last != 0L && ms < 12f) return@withFrameNanos true
                last = now
                s.step(ms, live = true, landed = landed != null)
            }
            if (!moving) { s.asleep(); last = 0L }
        }
    }

    fun roll() {
        if (s.busy) return
        val ready = m.ready()
        s.busy = true
        scope.launch {
            val before = landed
            if (still) {
                ready.await().onSuccess { r ->
                    m.land(r); landed = m.landed; list.requestScrollToItem(0)
                    s.set(r.covers, colourOf(r.pick.genre.hue))
                }.onFailure { toast(context, OFFLINE) }
                s.busy = false; s.frame++
                return@launch
            }
            s.wake()
            if (before != null) { list.animateScrollToItem(0); landed = null }
            val names = m.genres.filter { g -> g.lang in langs.orEmpty() }.ifEmpty { m.genres }.shuffled().take(40).map { it.title }
            var got: Ready? = null
            s.throwIt(before != null, names, ready = { ready.isCompleted }) {
                got = ready.getCompleted().getOrNull()
                got?.let { Triple(it.covers, it.pick.genre.title, colourOf(it.pick.genre.hue)) }
            }
            val r = got
            if (r == null) { s.busy = false; toast(context, OFFLINE); return@launch }
            m.land(r)
            s.wait(200f)
            landed = m.landed
            s.open()
            s.busy = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { root = it.positionInRoot() }) {
        val w = maxWidth.value
        val h = maxHeight.value + top.value
        val wide = w >= 600f && (w > h || w >= 840f)
        val panel = minOf(w * 0.44f, 440f)
        // Between the status bar and the dock, with room under it for the languages.
        val room = h - top.value - dock.value - 80f
        s.w = w; s.h = h; s.wide = wide
        s.size = minOf(124f, room * 0.44f, w * 0.32f)
        s.centre = Offset(w / 2, if (h > 700f) h * 0.435f else top.value + room / 2 + 8f)
        val head = if (wide) h - dock.value - top.value else minOf(330f, h * 0.5f) - top.value
        s.hero = if (wide) Offset(panel / 2, h * 0.36f) else Offset(w / 2, 140f)
        s.fade = if (wide) panel + 50f else minOf(300f, h * 0.45f)
        val scrolled by remember(wide) { derivedStateOf { if (wide) 0f else if (list.firstVisibleItemIndex > 0) 9999f else with(density) { list.firstVisibleItemScrollOffset.toDp().value } } }
        LaunchedEffect(w, h) { if (landed != null && !s.busy) { s.set(landed?.covers, colourOf(landed!!.genre.hue)) }; if (landed == null && !s.busy) s.pos = Offset.Unspecified; s.frame++; s.wake() }

        val layers = listOf(rememberGraphicsLayer(), rememberGraphicsLayer(), rememberGraphicsLayer())
        // The whole screen, up under the status bar and down under the dock.
        Spacer(
            Modifier.full(top).drawBehind {
                s.frame
                s.scrolled = if (landed != null) scrolled else 0f
                with(s) { draw(layers, p.canvas, p.surfaceHigh, light = !p.dark) }
            },
        )

        val open = landed
        if (open != null) {
            Opened(m, open, s, list, wide, panel, head, top.value, root, onRoll = ::roll)
            // Songs going up under the status bar fade out; over the wall there's nothing to hide.
            if (!wide) com.verza.ui.kit.TopScrim(16.dp) { smooth(head - 60f, head, scrolled) }
        } else {
            // The word in the drop, which goes where it goes.
            val word = s.word
            if (word != null) {
                val fit = remember(word, s.size, name) { with(density) { fit(word, measurer, density, name, s.size * 1.5f * density.density, 56.dp.toPx()) } }
                Text(
                    fit.text, style = name.copy(fontSize = with(density) { fit.px.toSp() }, lineHeight = with(density) { (fit.px * 1.04f).toSp() }, letterSpacing = name.letterSpacing),
                    color = if (p.dark) Color.White else p.ink, textAlign = TextAlign.Center, softWrap = false,
                    modifier = Modifier.layout { measurable, _ ->
                        val t = measurable.measure(androidx.compose.ui.unit.Constraints())
                        layout(0, 0) { t.placeWithLayer(-t.width / 2, -t.height / 2) {
                            s.frame
                            translationX = s.pos.x * this.density; translationY = (s.pos.y - top.value) * this.density
                            scaleX = s.wordScale; scaleY = s.wordScale
                        } }
                    }.semantics { if (s.busy) contentDescription = "" },
                )
            }
            if (!s.busy) {
                val source = remember { MutableInteractionSource() }
                val go by rememberUpdatedState(::roll)
                Box(
                    Modifier.offset((s.centre.x - s.size).dp, (s.centre.y - s.size - top.value).dp).size((s.size * 2).dp).clip(CircleShape)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                fun at(o: Offset) = Offset(o.x / this.density + s.centre.x - s.size, o.y / this.density + s.centre.y - s.size)
                                s.held = true; s.finger = at(down.position); s.wobble()
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                do { val e = awaitPointerEvent(); e.changes.firstOrNull()?.let { s.finger = at(it.position) } } while (e.changes.any { it.pressed })
                                s.held = false; s.finger = null
                            }
                        }
                        .clickable(source, null, onClickLabel = "pick a genre") { go() }
                        .semantics { role = Role.Button; contentDescription = "Random" },
                )
                LanguagePill(langsLabel(langs ?: listOf("English")), Modifier.align(Alignment.TopCenter).offset(y = (if (h > 700f) s.centre.y + s.size + 60f else s.centre.y + s.size + 14f).dp - top), onClick = { m.choosing = true })
            }
        }
    }
}

/** Over its parent whole, and up by [top] under the status bar. */
internal fun Modifier.full(top: androidx.compose.ui.unit.Dp) = layout { m, c ->
    val up = top.roundToPx()
    val it = m.measure(androidx.compose.ui.unit.Constraints.fixed(c.maxWidth, c.maxHeight + up))
    layout(c.maxWidth, c.maxHeight) { it.place(0, -up) }
}

@Composable
private fun LanguagePill(text: String, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier.heightIn(min = 48.dp).clip(CircleShape).background(p.cell.copy(alpha = 0.92f)).clickable(onClick = onClick)
            .semantics { role = Role.Button; contentDescription = "Languages: $text" }.padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Type.Headline.copy(fontSize = Type.RowSubtitle.fontSize), color = p.ink, maxLines = 1) }
}

private val Fly = CubicBezierEasing(0.4f, 0f, 0.1f, 1f)
private val NameFly = CubicBezierEasing(0.45f, 0f, 0.08f, 1f)

/** The genre's page: its name on the wall, the drop for its Play key, and its songs. */
@Composable
private fun Opened(m: RandomModel, l: Landed, s: DropStage, list: androidx.compose.foundation.lazy.LazyListState, wide: Boolean, panel: Float, head: Float, top: Float, root: Offset, onRoll: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val now by context.graph.player.state.collectAsState()
    val from = now.from === l
    val style = Type.Title
    val dock = LocalDockHeight.current
    val rolling = s.busy
    // Since it opened, 0 to 1 over [ms] after [delay]; 1 once it's all still.
    fun since(delay: Float, ms: Float): Float { if (s.opened.isNaN()) return 1f; s.frame; return ((s.t - s.opened - delay) / ms).coerceIn(0f, 1f) }
    fun Modifier.arrive(delay: Float) = graphicsLayer { val e = com.verza.ui.kit.EaseOut.transform(since(delay, 420f)); alpha = e; translationY = (1 - e) * 12.dp.toPx() }

    val header: @Composable () -> Unit = {
        val width = if (wide) panel - 48f - 92f else s.w - 40f - 92f
        val fit = remember(l, width, style) { with(density) { fit(l.genre.title, measurer, density, style, width.dp.toPx(), 54.dp.toPx()) } }
        val drop = remember(l, s.size, style) { with(density) { fit(l.genre.title, measurer, density, style, s.size * 1.5f * density.density, 56.dp.toPx()) } }
        var at by remember { mutableStateOf(Offset.Zero) }
        Row(Modifier.fillMaxWidth().height(head.dp).padding(start = if (wide) 24.dp else 20.dp, end = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    fit.text, color = p.ink, softWrap = false,
                    style = style.copy(fontSize = with(density) { fit.px.toSp() }, lineHeight = with(density) { (fit.px * 1.04f).toSp() }),
                    modifier = Modifier.onGloballyPositioned { at = it.positionInRoot() - root }
                        .graphicsLayer {
                            val x = NameFly.transform(since(0f, 640f))
                            val k = drop.px / fit.px
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = (s.centre.x * this.density - size.width * k / 2 - at.x) * (1 - x)
                            translationY = ((s.centre.y - top) * this.density - size.height * k / 2 - at.y) * (1 - x)
                            scaleX = mix(k, 1f, x); scaleY = scaleX
                        }.semantics { heading(); liveRegion = LiveRegionMode.Polite },
                )
                Text("An endless playlist, in ${l.genre.lang}", style = Type.RowSubtitle, color = p.ink.copy(alpha = 0.82f), modifier = Modifier.padding(top = 10.dp).arrive(300f))
                if (wide) Actions(m, l, rolling, Modifier.padding(top = 16.dp), onRoll) { arrive(it) }
            }
            val playing = from && now.playing
            Box(
                Modifier.size(76.dp).onGloballyPositioned {
                    val c = it.positionInRoot() - root
                    // As laid out at the top of the list: the stage takes the scrolling off it itself.
                    if (!rolling || !s.opened.isNaN()) s.key = Offset(c.x / density.density + 38f, c.y / density.density + 38f + top + s.scrolled)
                }.clip(CircleShape).clickable(remember { MutableInteractionSource() }, null) {
                    s.wobble()
                    if (from) context.graph.player.toggle() else m.play(l, 0)
                }.semantics { role = Role.Button; contentDescription = if (playing) "Pause" else "Play" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(40.dp).graphicsLayer {
                    val x = since(440f, 300f); alpha = x; scaleX = mix(0.3f, 1f, com.verza.ui.kit.EaseOut.transform(x)); scaleY = scaleX
                })
            }
        }
    }
    val songs: @Composable (Modifier) -> Unit = { modifier ->
        LazyColumn(modifier, state = list, contentPadding = PaddingValues(top = if (wide) 8.dp else 0.dp, bottom = 16.dp + dock)) {
            if (!wide) {
                item(key = "head") { header() }
                item(key = "acts") { Actions(m, l, rolling, Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp), onRoll) { arrive(it) } }
            }
            itemsIndexed(l.songs, key = { i, it -> "$i${it.id}" }) { i, song ->
                if (i >= l.songs.size - 12) LaunchedEffect(l, l.songs.size) { m.moreSoon(l) }
                SongRow(l, song, playing = from && now.song?.id == song.id, i, s, top, root, ::since) { m.play(l, i) }
            }
            item(key = "tail") { Text("More songs are added as you listen", style = Type.Small, color = p.inkMuted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) }
        }
    }
    if (wide) Row(Modifier.fillMaxSize()) {
        Box(Modifier.width(panel.dp).fillMaxHeight()) { header() }
        songs(Modifier.weight(1f))
    } else songs(Modifier.fillMaxSize())
}

@Composable
private fun Actions(m: RandomModel, l: Landed, rolling: Boolean, modifier: Modifier, onRoll: () -> Unit, arrive: Modifier.(Float) -> Modifier) {
    val p = LocalPalette.current
    val context = LocalContext.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Word(if (l.saved) "Saved" else if (l.saving) "Saving" else "Save", p.ink, Modifier.arrive(360f), icon = if (l.saved) Icons.Rounded.Check else Icons.Rounded.Add) { m.save(l) { toast(context, it) } }
        Word("Reroll", p.ink, Modifier.arrive(410f), icon = Icons.Rounded.Casino) { if (!rolling) onRoll() }
    }
}

/** A song. Its cover comes off the wall and into the list as the page opens. */
@Composable
private fun SongRow(l: Landed, song: Song, playing: Boolean, i: Int, s: DropStage, top: Float, root: Offset, since: (Float, Float) -> Float, onClick: () -> Unit) {
    var at by remember { mutableStateOf(Offset.Zero) }
    ListRow(
        song.title, song.artist, onClick = onClick, modifier = Modifier.padding(horizontal = 20.dp), playing = playing, clipped = s.opened.isNaN(),
        words = Modifier.graphicsLayer { alpha = if (i > 12) 1f else since(480f + i * 48f, 260f) },
        leading = {
            val fly = Modifier.padding(vertical = 6.dp).onGloballyPositioned { at = it.positionInRoot() - root }.graphicsLayer {
                val raw = if (i > 12) 1f else since(60f + i * 48f, 720f)
                if (raw >= 1f) return@graphicsLayer
                val x = 1 - Fly.transform(raw)
                val spot = s.spot(i)
                translationX = ((spot.x - 24f) * this.density - at.x) * x
                translationY = ((spot.y - top - 24f) * this.density - at.y) * x
                val k = mix(1f, 112f * 0.91f / 48f, x); scaleX = k; scaleY = k
                rotationZ = -12f * x
                alpha = (raw / 0.12f).coerceAtMost(1f)
            }
            val piece = if (s.opened.isNaN()) null else l.piece(song)
            val covers = l.covers
            if (piece != null && covers != null) androidx.compose.foundation.Image(
                remember(l, piece) { val px = covers.height; androidx.compose.ui.graphics.painter.BitmapPainter(covers.asImageBitmap(), androidx.compose.ui.unit.IntOffset(piece * px, 0), androidx.compose.ui.unit.IntSize(px, px)) },
                null, fly.size(48.dp).clip(com.verza.ui.look.LocalLook.current.cover(48.dp)),
            ) else Cover(song.art?.let { artAt(it, 226) }, 48.dp, fly)
        },
        trailing = { SongMenu(song) },
    )
}
