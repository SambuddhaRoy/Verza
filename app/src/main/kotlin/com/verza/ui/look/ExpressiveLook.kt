package com.verza.ui.look

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import coil3.compose.AsyncImage
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import com.verza.R
import com.verza.data.Section
import com.verza.data.artAt
import com.verza.playback.NowPlaying
import com.verza.ui.kit.enterTween
import com.verza.ui.kit.exitTween
import com.verza.ui.kit.popOn
import com.verza.ui.kit.settle
import com.verza.ui.theme.LocalPalette
import com.verza.ui.theme.Palette
import com.verza.ui.theme.Type
import kotlin.math.PI
import kotlin.math.sin

/**
 * Expressive: Material 3 Expressive, after m3.material.io's Styles (read December 2026), louder in its
 * type. What follows from the guidelines:
 *
 * - Colour: the whole app wears one scheme made from the playing cover (the listener's ask; the
 *   guidelines allow a media app to be content-coloured throughout). With no colourful cover, the
 *   wallpaper's (Android 12 and up) or Material's baseline. It follows the system's contrast setting.
 *   Roles are used as paired: on-X on X only.
 * - Shape from the corner scale (12 for small covers, 28 for large ones and the mini player, 48 for
 *   Now Playing's hero cover, full for keys); the abstract shapes kept to imagery, each with one
 *   meaning: an artist is a 12-sided cookie, a mix keeps its own shape everywhere, the mini player's
 *   cover morphs from a circle to a cookie while it plays. Morphs are off with animations off.
 * - Type: Material's whole scale (sizes, line heights, weights, tracking) in Google Sans Flex, Material 3
 *   Expressive's own face; the emphasized styles mark the primary button and the selected tab.
 * - Motion: the expressive scheme's springs, spatial for what moves or changes shape, effects for
 *   colour and fades; Now Playing grows out of the mini player (a container transform).
 * - Elevation is tonal: no shadows, surface containers for what floats. Icons are Rounded, filled
 *   where selected and outlined where not. Spacing on the 8 dp scale (20 dp, 2.5x, for the margin the
 *   rest of the app's lists use).
 *
 * Google Sans Flex is OFL (licence in assets/licenses). Picking a font in Settings replaces it.
 */
object ExpressiveLook : Look("expressive", "Expressive", "Colours from the cover, playful shapes, livelier motion") {
    /** Material's own violet: the source with no cover, and the static baseline's primary. */
    private val Violet = Color(0xFF6750A4)

    override fun palette(swatches: List<Color>, dark: Boolean): Palette =
        paletteOf(coverScheme(swatches, dark, 0.0) ?: baseline(dark))

    override fun palette(swatches: List<Color>, dark: Boolean, context: android.content.Context): Palette {
        return paletteOf(coverScheme(swatches, dark, contrast(context)) ?: if (Build.VERSION.SDK_INT >= 31) (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)) else baseline(dark))
    }

    /** Random's page, in its genre's own colour. */
    @Composable override fun Random(m: com.verza.ui.random.RandomModel) = com.verza.ui.random.ShapePage(m)
    internal fun forHue(hue: Int, dark: Boolean, context: android.content.Context) = paletteOf(
        // Tonal Spot, not the cover's Fidelity, which would make the header as bright as the seed.
        dynamicColorScheme(seedColor = Color(com.materialkolor.hct.Hct.from(hue.toDouble(), 52.0, 58.0).toInt()), isDark = dark, style = PaletteStyle.TonalSpot, contrastLevel = contrast(context), specVersion = ColorSpec.SpecVersion.SPEC_2025),
    )

    /** Standard 0, medium 0.5, high 1: Android 14's own setting, which the system's schemes already follow. */
    private fun contrast(context: android.content.Context) = if (Build.VERSION.SDK_INT >= 34) context.getSystemService(android.app.UiModeManager::class.java).contrast.toDouble() else 0.0

    private fun baseline(dark: Boolean) = if (dark) darkColorScheme() else lightColorScheme()

    /**
     * The cover's scheme, or null with no colourful cover (then the pages' serves). Fidelity keeps the
     * source's own tone where contrast allows, so the screen looks like the record.
     */
    private fun coverScheme(swatches: List<Color>, dark: Boolean, contrast: Double): ColorScheme? {
        val hsv = FloatArray(3)
        fun hsvOf(c: Color) = hsv.also { android.graphics.Color.colorToHSV(c.toArgb(), it) }
        val vivid = swatches.maxByOrNull { hsvOf(it).let { h -> h[1] * (0.4f + h[2]) } }?.takeIf { hsvOf(it)[1] > 0.12f } ?: return null
        return dynamicColorScheme(seedColor = vivid, isDark = dark, style = PaletteStyle.Fidelity, contrastLevel = contrast, specVersion = ColorSpec.SpecVersion.SPEC_2025)
    }

    private fun paletteOf(c: ColorScheme, media: Palette? = null) = Palette(
        canvas = c.surface, ink = c.onSurface, inkMuted = c.onSurfaceVariant,
        accent = c.primary, onAccent = c.onPrimary,
        surface = c.surfaceContainer, surfaceHigh = c.surfaceContainerHighest,
        line = c.outlineVariant, fill = c.secondaryContainer,
        cell = c.surfaceContainerHigh, grouped = c.surface,
        scheme = c, media = media,
    )

    override val flat = true
    override val ownFaces = true
    override val edgeFade = false

    override fun cover(size: Dp): Shape = RoundedCornerShape(if (size in 1.dp..64.dp) 12.dp else 28.dp)
    override val group: Shape = RoundedCornerShape(28.dp)
    override val heroCorner: Dp = 48.dp

    override fun dockHeight(playing: Boolean, wide: Boolean): Dp = if (wide) 80.dp else 80.dp + (if (playing) 72.dp else 0.dp)

    override fun nowPlaying(page: Palette) = page.media ?: page

    private val DisplayFace = Fonts.GoogleSansDisplay
    private val TextFace = Fonts.GoogleSansText

    /**
     * Material's type scale, all thirty styles at their own sizes, line heights, weights and tracking, in
     * Google Sans Flex: the brand typeface (display, headline) at its display optical size, the plain one
     * (title, body, label) at its text size.
     */
    override val scale: Typography = Typography().let { s ->
        fun TextStyle.brand() = copy(fontFamily = DisplayFace)
        fun TextStyle.plain() = copy(fontFamily = TextFace)
        Typography(
            displayLarge = s.displayLarge.brand(), displayMedium = s.displayMedium.brand(), displaySmall = s.displaySmall.brand(),
            headlineLarge = s.headlineLarge.brand(), headlineMedium = s.headlineMedium.brand(), headlineSmall = s.headlineSmall.brand(),
            titleLarge = s.titleLarge.plain(), titleMedium = s.titleMedium.plain(), titleSmall = s.titleSmall.plain(),
            bodyLarge = s.bodyLarge.plain(), bodyMedium = s.bodyMedium.plain(), bodySmall = s.bodySmall.plain(),
            labelLarge = s.labelLarge.plain(), labelMedium = s.labelMedium.plain(), labelSmall = s.labelSmall.plain(),
            displayLargeEmphasized = s.displayLargeEmphasized.brand(), displayMediumEmphasized = s.displayMediumEmphasized.brand(), displaySmallEmphasized = s.displaySmallEmphasized.brand(),
            headlineLargeEmphasized = s.headlineLargeEmphasized.brand(), headlineMediumEmphasized = s.headlineMediumEmphasized.brand(), headlineSmallEmphasized = s.headlineSmallEmphasized.brand(),
            titleLargeEmphasized = s.titleLargeEmphasized.plain(), titleMediumEmphasized = s.titleMediumEmphasized.plain(), titleSmallEmphasized = s.titleSmallEmphasized.plain(),
            bodyLargeEmphasized = s.bodyLargeEmphasized.plain(), bodyMediumEmphasized = s.bodyMediumEmphasized.plain(), bodySmallEmphasized = s.bodySmallEmphasized.plain(),
            labelLargeEmphasized = s.labelLargeEmphasized.plain(), labelMediumEmphasized = s.labelMediumEmphasized.plain(), labelSmallEmphasized = s.labelSmallEmphasized.plain(),
        )
    }

    override val type = Types(
        masthead = scale.displaySmall,
        section = scale.headlineSmall,
        title = scale.headlineLarge,
        headline = scale.titleMedium,
        rowTitle = scale.bodyLarge,
        rowSubtitle = scale.bodyMedium,
        body = scale.bodyLarge,
        small = scale.bodySmall.copy(fontFeatureSettings = "tnum"),
        tab = scale.labelMedium,
    )

    @Composable override fun Masthead(title: String, modifier: Modifier, dateline: String?, trailing: (@Composable () -> Unit)?) {
        val p = LocalPalette.current
        Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                if (dateline != null) Text(dateline, style = Type.Headline, color = p.accent)
                Text(case.of(title), style = Type.Masthead, color = p.ink, modifier = Modifier.semantics { heading() })
            }
            trailing?.invoke()
        }
    }

    @Composable override fun SectionTitle(text: String, modifier: Modifier) {
        Text(case.of(text), style = Type.Section, color = LocalPalette.current.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = modifier.padding(top = 24.dp, bottom = 12.dp).semantics { heading() })
    }

    /**
     * Material's medium buttons (56 dp), which square off under the finger. The one to press is filled
     * with its words emphasized; the rest are tonal.
     */
    @Composable override fun Button(text: String, color: Color, modifier: Modifier, icon: ImageVector?, enabled: Boolean, onClick: () -> Unit) {
        val tick = com.verza.ui.kit.rememberTick()
        val primary = color == LocalPalette.current.accent
        val height = ButtonDefaults.MediumContainerHeight
        val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            if (icon != null) { Icon(icon, null, Modifier.size(ButtonDefaults.MediumIconSize)); Spacer(Modifier.width(ButtonDefaults.MediumIconSpacing)) }
            Text(case.of(text), style = if (primary) Type.Headline.copy(fontWeight = scale.titleMediumEmphasized.fontWeight) else Type.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val press = { tick(); onClick() }
        val m = modifier.heightIn(min = height)
        if (primary) Button(onClick = press, shapes = ButtonDefaults.shapesFor(height), modifier = m, enabled = enabled, contentPadding = ButtonDefaults.MediumContentPadding, content = content)
        else FilledTonalButton(onClick = press, shapes = ButtonDefaults.shapesFor(height), modifier = m, enabled = enabled, contentPadding = ButtonDefaults.MediumContentPadding, content = content)
    }

    /** Lists sit on the page with room between rows, not lines. */
    @Composable override fun Divider(start: Dp) = Spacer(Modifier.height(2.dp))

    /** Covers across; an artist cut into a cookie, a mix into its own shape (the same one wherever it shows). */
    @Composable override fun Shelf(section: Section, onOpen: (String) -> Unit) {
        val p = LocalPalette.current
        val cookie = MaterialShapes.Cookie12Sided.toShape()
        val mixShapes = MixPolygons.map { it.toShape() }
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(section.cards, key = { i, _ -> i }) { _, card ->
                val artist = card.page?.startsWith("UC") == true
                val shape = when {
                    artist -> cookie
                    card.page?.startsWith("mix:") == true -> mixShapes[Math.floorMod(card.page.hashCode(), mixShapes.size)]
                    else -> cover(156.dp)
                }
                val source = remember { MutableInteractionSource() }
                val align = if (artist) TextAlign.Center else TextAlign.Start
                Column(
                    Modifier.width(156.dp).clip(RoundedCornerShape(12.dp)).clickable(source, ripple(), onClick = cardAction(card, onOpen)),
                    horizontalAlignment = if (artist) Alignment.CenterHorizontally else Alignment.Start,
                ) {
                    AsyncImage(card.art?.let { artAt(it, 544) }, null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(156.dp).clip(shape).background(p.scheme?.surfaceContainerHighest ?: p.surfaceHigh))
                    Text(cardTitle(card), style = Type.Headline, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align, modifier = Modifier.padding(top = 8.dp))
                    Text(card.subtitle.substringBefore(" • "), style = Type.RowSubtitle, color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align)
                }
            }
        }
    }

    /** The playing song on a card in the cover's colours, over Material's short navigation bar. */
    @Composable override fun Dock(state: DockState, modifier: Modifier) {
        val p = LocalPalette.current
        val motion = MaterialTheme.motionScheme
        val tick = com.verza.ui.kit.rememberTick(android.view.HapticFeedbackConstants.CLOCK_TICK)
        Column(modifier.fillMaxWidth()) {
            state.downloads?.let { DownloadsLine(it, p.inkMuted) }
            // A medium or expanded window: Material's short bar with its items centred, icon beside label,
            // and the playing song on the same row, so a phone on its side keeps its height for the page.
            if (state.wide) Row(Modifier.fillMaxWidth().background(p.surface).navigationBarsPadding().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { MiniPlayer(state.now, state.openPlayer) }
                // The bar's items in a row of their own: the bar itself wants the whole width, and asked for
                // less (IntrinsicSize) its centred layout crashes.
                Row(Modifier.height(64.dp).padding(end = 12.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    for (tab in state.tabs) {
                        val on = tab.route == state.current
                        ShortNavigationBarItem(
                            selected = on, onClick = { if (!on) tick(); state.go(tab.route) },
                            icon = { Icon(if (on) tab.icon else tab.idle ?: tab.icon, null) },
                            label = { Text(tab.label, style = if (on) Type.Tab.copy(fontWeight = scale.labelMediumEmphasized.fontWeight) else Type.Tab) },
                            iconPosition = androidx.compose.material3.NavigationItemIconPosition.Start,
                        )
                    }
                }
            } else AnimatedVisibility(
                state.now.song != null,
                enter = expandVertically(motion.defaultSpatialSpec(), expandFrom = Alignment.Bottom) + fadeIn(motion.defaultEffectsSpec()),
                exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
            ) { MiniPlayer(state.now, state.openPlayer) }
            if (!state.wide) ShortNavigationBar(containerColor = p.surface) {
                for (tab in state.tabs) {
                    val on = tab.route == state.current
                    ShortNavigationBarItem(
                        selected = on, onClick = { if (!on) tick(); state.go(tab.route) },
                        icon = { Icon(if (on) tab.icon else tab.idle ?: tab.icon, null) },
                        label = { Text(tab.label, style = if (on) Type.Tab.copy(fontWeight = scale.labelMediumEmphasized.fontWeight) else Type.Tab) },
                    )
                }
            }
        }
    }

    @Composable private fun MiniPlayer(now: NowPlaying, onOpen: () -> Unit) {
        val song = now.song ?: return
        val media = LocalPalette.current.let { it.media ?: it }
        val c = media.scheme ?: MaterialTheme.colorScheme
        val played by playedFraction(now)
        val still = com.verza.ui.kit.rememberStill()
        val at = LocalMiniPlayerAt.current
        // Round while paused; playing, it turns into a cookie (a state change, which is what a morph is for).
        val morph = animateFloatAsState(if (now.playing) 1f else 0f, if (still) snap() else MaterialTheme.motionScheme.defaultSpatialSpec(), label = "morph")
        val source = remember { MutableInteractionSource() }
        MaterialTheme(colorScheme = c) {
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).fillMaxWidth()
                    .onGloballyPositioned { at.rect = it.boundsInRoot() }
                    .clip(RoundedCornerShape(28.dp)).background(c.secondaryContainer)
                    .clickable(source, ripple(), onClick = onOpen).semantics { contentDescription = "Now playing: ${song.title}" },
            ) {
                Row(Modifier.height(60.dp).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    AnimatedContent(
                        song, label = "song", modifier = Modifier.weight(1f), contentKey = { it.id },
                        // A frequent change: no bounce, the fade as Material's effects.
                        transitionSpec = { (slideInVertically(settle()) { it / 2 } + fadeIn(enterTween())) togetherWith (slideOutVertically(settle()) { -it / 2 } + fadeOut(exitTween())) },
                    ) { shown ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(shown.art?.let { artAt(it, 226) }, null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(48.dp).graphicsLayer { shape = MorphShape(CoverMorph, morph.value.coerceIn(0f, 1f)); clip = true }.background(c.surfaceContainerHighest))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(com.verza.data.shownTitle(shown.title, shown.artist), style = Type.Headline, color = c.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(shown.artist, style = Type.RowSubtitle, color = c.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    PlayPauseNext(now, c.onSecondaryContainer, 28.dp)
                }
                // Still, as the scrubber's: a travelling wave would redraw every page each frame.
                LinearWavyProgressIndicator(
                    progress = { played }, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp).height(6.dp),
                    amplitude = { if (now.playing) 1f else 0f }, wavelength = 20.dp, waveSpeed = 0.dp,
                )
            }
        }
    }

    /** Immersed in the cover's colour: its container at the top, into the page. */
    @Composable override fun NowPlayingBackground(art: String?) {
        val p = LocalPalette.current
        val top = p.scheme?.primaryContainer ?: p.surfaceHigh
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to top, 0.55f to p.canvas, 1f to p.canvas)))
    }

    @Composable override fun NowPlayingCover(art: String?, side: Dp, rest: Float, swell: Float, fly: Float, label: String?) {
        if (fly > 0f || label != null) return GlassNowPlayingCover(art, side, rest, swell, fly, label)
        AsyncImage(art, null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(side).graphicsLayer { scaleX = rest; scaleY = rest }.clip(RoundedCornerShape(heroCorner)).background(LocalPalette.current.surfaceHigh))
    }

    /** Material's large toggle icon button (96 dp): round while paused, square while it plays, squeezed while pressed. */
    @Composable override fun PlayButton(playing: Boolean, onClick: () -> Unit) {
        val p = LocalPalette.current
        val tick = com.verza.ui.kit.rememberTick()
        FilledIconToggleButton(
            checked = playing, onCheckedChange = { tick(); onClick() },
            modifier = Modifier.size(IconButtonDefaults.largeContainerSize()),
            shapes = IconButtonDefaults.toggleableShapes(IconButtonDefaults.largeRoundShape, IconButtonDefaults.largePressedShape, IconButtonDefaults.largeSquareShape),
            colors = IconButtonDefaults.filledIconToggleButtonColors(containerColor = p.accent, contentColor = p.onAccent, checkedContainerColor = p.accent, checkedContentColor = p.onAccent),
        ) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", Modifier.size(IconButtonDefaults.largeIconSize))
        }
    }

    /** Material's wavy progress, still: the played part a wave, flattening under the finger; a gap; the track; a bar for the thumb. */
    override fun DrawScope.scrubber(shown: Float, dragging: Float, p: Palette) {
        val mid = size.height / 2
        val x = size.width * shown
        val stroke = 4.dp.toPx()
        val gap = 6.dp.toPx()
        val amp = 3.dp.toPx() * (1f - dragging)
        val length = 32.dp.toPx()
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
        val h = (20f + 8f * dragging) * density
        drawRoundRect(p.accent, Offset(x - stroke / 2, mid - h / 2), Size(stroke, h), CornerRadius(stroke / 2))
    }

    private val MixPolygons = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Arch, MaterialShapes.Cookie6Sided)
    private val CoverMorph by lazy { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
}

/** [morph] at [progress], scaled from its unit square to the size it clips. */
internal class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress, android.graphics.Path())
        path.transform(android.graphics.Matrix().apply { setScale(size.width, size.height) })
        return Outline.Generic(path.asComposePath())
    }
}

/** Material's emphasized easing (two cubics, as its spec gives them), for the container transform. */
val EmphasizedEasing: Easing = android.view.animation.PathInterpolator(
    android.graphics.Path().apply { moveTo(0f, 0f); cubicTo(0.05f, 0f, 0.133333f, 0.06f, 0.166666f, 0.4f); cubicTo(0.208333f, 0.82f, 0.25f, 1f, 1f, 1f) },
).let { Easing { t -> it.getInterpolation(t) } }

/**
 * Now Playing growing out of the mini player at [at] as [shown] goes 0 to 1: a container (the mini
 * player's colour, [from], turning into the page's, [to]) widening from its rounded rect to the screen,
 * the page fading in on it once the mini player is covered.
 */
fun Modifier.growFrom(at: MiniPlayerAt, shown: State<Float>, from: Color, to: Color): Modifier = drawWithContent {
    val page = this
    val k = shown.value
    val start = at.rect.takeIf { it.width > 0f } ?: Rect(0f, size.height - 160.dp.toPx(), size.width, size.height)
    val rect = lerp(start, Rect(Offset.Zero, size), k)
    val corner = (1f - k) * 28.dp.toPx()
    val path = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(corner))) }
    clipPath(path) {
        drawRect(androidx.compose.ui.graphics.lerp(from, to, (k / 0.4f).coerceIn(0f, 1f)))
        page.drawContent()
    }
}

/** The page's own fade within [growFrom]: after the container has covered the mini player. */
fun Modifier.growFade(shown: State<Float>): Modifier = graphicsLayer { alpha = ((shown.value - 0.15f) / 0.45f).coerceIn(0f, 1f) }
