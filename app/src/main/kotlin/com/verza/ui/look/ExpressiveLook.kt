package com.verza.ui.look

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarDefaults
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import com.verza.R
import com.verza.data.Section
import com.verza.data.artAt
import com.verza.playback.NowPlaying
import com.verza.ui.kit.Cover
import com.verza.ui.kit.enterTween
import com.verza.ui.kit.exitTween
import com.verza.ui.kit.give
import com.verza.ui.kit.popOn
import com.verza.ui.kit.settle
import com.verza.ui.kit.squish
import com.verza.ui.theme.LocalPalette
import com.verza.ui.theme.Palette
import com.verza.ui.theme.Type
import kotlin.math.PI
import kotlin.math.sin

/**
 * Expressive: Material 3 Expressive, as Verza Lite wears it, louder. Tonal colour made from the playing
 * cover (materialkolor's Vibrant scheme, so a grey cover still gets colour), flat panes where Glass has
 * glass, buttons that change shape under the finger, mixes cut into Material's cookie and clover shapes,
 * a play key that squares up while it plays, and a wavy line for how far in the song is.
 *
 * Its faces are Collletttivo's (OFL, licences in assets/licenses): Ribes Black, round and chunky, names
 * every page, section and song; Apfel Grotezk is the text. Picking a font in Settings replaces both.
 */
object ExpressiveLook : Look("expressive", "Expressive", "Bold colour from the cover, playful shapes, big type") {
    /** Material's own violet, for when nothing's playing or the cover has no colour. */
    private val Violet = Color(0xFF6750A4)

    override fun palette(swatches: List<Color>, dark: Boolean): Palette {
        val hsv = FloatArray(3)
        val vivid = swatches.maxByOrNull {
            android.graphics.Color.colorToHSV(it.toArgb(), hsv); hsv[1] * (0.4f + hsv[2])
        }?.takeIf { android.graphics.Color.colorToHSV(it.toArgb(), hsv); hsv[1] > 0.12f }
        val c = dynamicColorScheme(seedColor = vivid ?: Violet, isDark = dark, style = PaletteStyle.Vibrant, specVersion = ColorSpec.SpecVersion.SPEC_2025)
        return Palette(
            canvas = c.surface, ink = c.onSurface, inkMuted = c.onSurfaceVariant,
            accent = c.primary, onAccent = c.onPrimary,
            surface = c.surfaceContainer, surfaceHigh = c.surfaceContainerHighest,
            line = c.outlineVariant, fill = c.secondaryContainer,
            cell = c.surfaceContainerHigh, grouped = c.surface,
            scheme = c,
        )
    }

    override val flat = true
    override val ownFaces = true
    override val edgeFade = false

    override fun cover(size: Dp): Shape = RoundedCornerShape(if (size in 1.dp..64.dp) 12.dp else 28.dp)
    override val group: Shape = RoundedCornerShape(28.dp)

    override fun dockHeight(playing: Boolean): Dp = 80.dp + (if (playing) 72.dp else 0.dp)

    override fun nowPlaying(page: Palette) = page

    private val DisplayFace = FontFamily(Font(R.font.ribes_black, FontWeight.Black))
    private val TextFace = FontFamily(Font(R.font.apfel_grotezk, FontWeight.Normal), Font(R.font.apfel_grotezk_fett, FontWeight.Bold))

    override val type = Types(
        masthead = TextStyle(fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontSize = 44.sp, lineHeight = 50.sp, letterSpacing = (-0.01).em),
        section = TextStyle(fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontSize = 23.sp, lineHeight = 29.sp),
        title = TextStyle(fontFamily = DisplayFace, fontWeight = FontWeight.Black, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.01).em),
        headline = TextStyle(fontFamily = TextFace, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 21.sp),
        rowTitle = TextStyle(fontFamily = TextFace, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 21.sp),
        rowSubtitle = TextStyle(fontFamily = TextFace, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp),
        body = TextStyle(fontFamily = TextFace, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
        small = TextStyle(fontFamily = TextFace, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
        tab = TextStyle(fontFamily = TextFace, fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 15.sp),
    )

    @Composable override fun Masthead(title: String, modifier: Modifier, dateline: String?, trailing: (@Composable () -> Unit)?) {
        val p = LocalPalette.current
        Row(modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                if (dateline != null) Text(dateline, style = Type.Headline.copy(fontSize = 15.sp), color = p.accent)
                Text(case.of(title), style = Type.Masthead, color = p.ink, modifier = Modifier.semantics { heading() })
            }
            trailing?.invoke()
        }
    }

    @Composable override fun SectionTitle(text: String, modifier: Modifier) {
        Text(case.of(text), style = Type.Section, color = LocalPalette.current.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = modifier.padding(top = 28.dp, bottom = 12.dp).semantics { heading() })
    }

    /** Material's buttons, which round off further under the finger; the one to press filled, the rest tonal. */
    @Composable override fun Button(text: String, color: Color, modifier: Modifier, icon: ImageVector?, enabled: Boolean, onClick: () -> Unit) {
        val tick = com.verza.ui.kit.rememberTick()
        val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, style = Type.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val press = { tick(); onClick() }
        val m = modifier.heightIn(min = 52.dp)
        if (color == LocalPalette.current.accent) Button(onClick = press, shapes = ButtonDefaults.shapes(), modifier = m, enabled = enabled, contentPadding = PaddingValues(horizontal = 24.dp), content = content)
        else FilledTonalButton(onClick = press, shapes = ButtonDefaults.shapes(), modifier = m, enabled = enabled, contentPadding = PaddingValues(horizontal = 24.dp), content = content)
    }

    /** Lists sit on the page with room between rows, not lines. */
    @Composable override fun Divider(start: Dp) = Spacer(Modifier.height(2.dp))

    /** Covers across; mixes cut into Material's shapes, artists into a cookie. */
    @Composable override fun Shelf(section: Section, onOpen: (String) -> Unit) {
        val p = LocalPalette.current
        val cookie = MaterialShapes.Cookie12Sided.toShape()
        val mixShapes = MixPolygons.map { it.toShape() }
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(section.cards, key = { i, _ -> i }) { i, card ->
                val artist = card.page?.startsWith("UC") == true
                val shape = when {
                    artist -> cookie
                    card.page?.startsWith("mix:") == true -> mixShapes[i % mixShapes.size]
                    else -> cover(156.dp)
                }
                val source = remember { MutableInteractionSource() }
                val align = if (artist) TextAlign.Center else TextAlign.Start
                Column(
                    Modifier.width(156.dp).squish(source, 0.95f).clickable(source, null, onClick = cardAction(card, onOpen)),
                    horizontalAlignment = if (artist) Alignment.CenterHorizontally else Alignment.Start,
                ) {
                    AsyncImage(card.art?.let { artAt(it, 544) }, null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(156.dp).clip(shape).background(p.scheme?.primaryContainer ?: p.surfaceHigh))
                    Text(cardTitle(card), style = Type.Headline.copy(fontSize = 15.sp, lineHeight = 20.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align, modifier = Modifier.padding(top = 10.dp))
                    Text(card.subtitle.substringBefore(" • "), style = Type.Small, color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align)
                }
            }
        }
    }

    /** The playing song on a tonal card over Material's short navigation bar. */
    @Composable override fun Dock(state: DockState, modifier: Modifier) {
        val p = LocalPalette.current
        val tick = com.verza.ui.kit.rememberTick(android.view.HapticFeedbackConstants.CLOCK_TICK)
        Column(modifier.fillMaxWidth()) {
            state.downloads?.let { DownloadsLine(it, p.accent) }
            AnimatedVisibility(
                state.now.song != null,
                enter = expandVertically(settle(), expandFrom = Alignment.Bottom) + fadeIn(enterTween()),
                exit = shrinkVertically(settle()) + fadeOut(exitTween()),
            ) { MiniPlayer(state.now, state.openPlayer) }
            ShortNavigationBar(containerColor = p.surface) {
                for (tab in state.tabs) {
                    val on = tab.route == state.current
                    ShortNavigationBarItem(
                        selected = on, onClick = { if (!on) tick(); state.go(tab.route) },
                        icon = { Icon(tab.icon, null) }, label = { Text(tab.label, style = Type.Tab) },
                    )
                }
            }
        }
    }

    @Composable private fun MiniPlayer(now: NowPlaying, onOpen: () -> Unit) {
        val song = now.song ?: return
        val p = LocalPalette.current
        val played by playedFraction(now)
        val cookie = MaterialShapes.Cookie9Sided.toShape()
        val source = remember { MutableInteractionSource() }
        Column(
            Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp).fillMaxWidth().squish(source, 0.98f)
                .clip(RoundedCornerShape(24.dp)).background(p.scheme?.secondaryContainer ?: p.surfaceHigh)
                .clickable(source, null, onClick = onOpen).semantics { contentDescription = "Now playing: ${song.title}" },
        ) {
            Row(Modifier.height(60.dp).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    song, label = "song", modifier = Modifier.weight(1f), contentKey = { it.id },
                    transitionSpec = { (slideInVertically(settle()) { it / 2 } + fadeIn(enterTween())) togetherWith (slideOutVertically(settle()) { -it / 2 } + fadeOut(exitTween())) },
                ) { shown ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(shown.art?.let { artAt(it, 226) }, null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(46.dp).clip(cookie).background(p.surfaceHigh))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(com.verza.data.shownTitle(shown.title, shown.artist), style = Type.Headline.copy(fontSize = 15.sp, lineHeight = 20.sp), color = p.scheme?.onSecondaryContainer ?: p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(shown.artist, style = Type.Small, color = (p.scheme?.onSecondaryContainer ?: p.ink).copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                PlayPauseNext(now, p.scheme?.onSecondaryContainer ?: p.ink, 28.dp)
            }
            // Still, as the scrubber's: a travelling wave would redraw every page each frame.
            LinearWavyProgressIndicator(
                progress = { played }, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp).height(6.dp),
                amplitude = { if (now.playing) 1f else 0f }, wavelength = 20.dp, waveSpeed = 0.dp,
            )
        }
    }

    /** A wash of the cover's colour from the top into the page. */
    @Composable override fun NowPlayingBackground(art: String?) {
        val p = LocalPalette.current
        val top = p.scheme?.primaryContainer ?: p.surfaceHigh
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to top, 0.55f to p.canvas, 1f to p.canvas)))
    }

    @Composable override fun NowPlayingCover(art: String?, side: Dp, rest: Float, swell: Float, fly: Float, label: String?) {
        if (fly > 0f || label != null) return GlassNowPlayingCover(art, side, rest, swell, fly, label)
        AsyncImage(art, null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(side).graphicsLayer { scaleX = rest; scaleY = rest }.clip(RoundedCornerShape(40.dp)).background(LocalPalette.current.surfaceHigh))
    }

    /** Round while paused; playing, it squares off, as Material's play keys do. */
    @Composable override fun PlayButton(playing: Boolean, onClick: () -> Unit) {
        val p = LocalPalette.current
        val corner by animateDpAsState(if (playing) 28.dp else 44.dp, give(), label = "corner")
        val source = remember { MutableInteractionSource() }
        val tick = com.verza.ui.kit.rememberTick()
        Box(
            Modifier.size(88.dp).squish(source, 0.9f).clip(RoundedCornerShape(corner)).background(p.accent)
                .clickable(source, null) { tick(); onClick() }.semantics { role = Role.Button },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", tint = p.onAccent, modifier = Modifier.size(40.dp).popOn(playing, 0.86f, give()))
        }
    }

    /** The played part a still wave, flattening under the finger; the rest a straight line after a gap; a bar for the thumb. */
    override fun DrawScope.scrubber(shown: Float, dragging: Float, p: Palette) {
        val mid = size.height / 2
        val x = size.width * shown
        val stroke = 4.dp.toPx()
        val gap = 6.dp.toPx()
        val amp = 3.5.dp.toPx() * (1f - dragging)
        val length = 30.dp.toPx()
        if (x + gap < size.width) drawLine(p.scheme?.secondaryContainer ?: p.fill, Offset(x + gap, mid), Offset(size.width, mid), stroke, StrokeCap.Round)
        if (x - gap > 0f) {
            val wave = Path().apply {
                moveTo(0f, mid)
                var at = 0f
                val step = 2.dp.toPx()
                while (at < x - gap) { at = minOf(at + step, x - gap); lineTo(at, mid + amp * sin(2 * PI * at / length).toFloat()) }
            }
            drawPath(wave, p.accent, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        val h = (18f + 6f * dragging) * density
        drawRoundRect(p.accent, Offset(x - stroke / 2, mid - h / 2), Size(stroke, h), CornerRadius(stroke / 2))
    }

    private val MixPolygons = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Arch, MaterialShapes.Cookie6Sided)
}
