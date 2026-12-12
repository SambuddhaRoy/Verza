package com.verza.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.verza.graph
import com.verza.ui.look.Fonts
import com.verza.ui.look.LocalLook
import com.verza.ui.look.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Rows, menus and the cards in a shelf. Covers take their shape from the look ([Look.cover]). */
val Corner = RoundedCornerShape(12.dp)

/** A cover's corner grows with it, as Apple's artwork does: a thumbnail's is small, a page's cover larger. */
fun artCorner(size: Dp) = RoundedCornerShape(if (size in 1.dp..64.dp) 6.dp else 10.dp)

/** An inset group of rows (Settings, the Library's index), the larger corner iOS gives them. */
val GroupCorner = RoundedCornerShape(22.dp)

val LocalPalette = staticCompositionLocalOf { Palette.from(emptyList(), dark = true) }

/** The current look's text styles, by the names the pages use. */
/** The look's styles in the face chosen (Settings > Look > Font); VerzaTheme provides them. */
val LocalTypes = staticCompositionLocalOf<com.verza.ui.look.Types?> { null }

object Type {
    private val types: com.verza.ui.look.Types @Composable @ReadOnlyComposable get() = LocalTypes.current ?: LocalLook.current.type
    /** A page's name. */
    val Masthead: TextStyle @Composable @ReadOnlyComposable get() = types.masthead
    /** A heading inside a page. */
    val Section: TextStyle @Composable @ReadOnlyComposable get() = types.section
    /** An album's or a song's name at the top of its page. */
    val Title: TextStyle @Composable @ReadOnlyComposable get() = types.title
    /** A button's words, an emphasised row. */
    val Headline: TextStyle @Composable @ReadOnlyComposable get() = types.headline
    val RowTitle: TextStyle @Composable @ReadOnlyComposable get() = types.rowTitle
    val RowSubtitle: TextStyle @Composable @ReadOnlyComposable get() = types.rowSubtitle
    /** Prose. */
    val Body: TextStyle @Composable @ReadOnlyComposable get() = types.body
    val Small: TextStyle @Composable @ReadOnlyComposable get() = types.small
    /** A tab's label. */
    val Tab: TextStyle @Composable @ReadOnlyComposable get() = types.tab
}

/** The colours in a cover, for [Palette.from]. */
fun swatchesOf(bitmap: android.graphics.Bitmap): List<Color> =
    androidx.palette.graphics.Palette.from(bitmap).generate().swatches.map { Color(it.rgb) }

/**
 * The colours of the cover at [url], once it has loaded. Until then, and while nothing is queued (as when
 * the app has just opened), the last ones: [initial] at first.
 */
@Composable
fun coverSwatches(url: String?, initial: List<Color> = emptyList()): List<Color> {
    val context = LocalContext.current
    // The state outlives a change of [url]: the old colours stay until the new ones are ready.
    return produceState(initial, url) {
        if (url == null) return@produceState
        // Small and in software: Palette reads the pixels, and it only needs a few of them.
        val request = ImageRequest.Builder(context).data(url).size(128).allowHardware(false).build()
        val bitmap = SingletonImageLoader.get(context).execute(request).image?.toBitmap() ?: return@produceState
        value = withContext(Dispatchers.Default) { swatchesOf(bitmap) }
    }.value
}

/**
 * The app's theme: [look]'s colours and type. [swatches] are the playing cover's colours. [font] is the
 * face chosen, as read before the first frame, so the app opens in it.
 *
 * The colours are worked out off the main thread and change in one step. The accent used to ease over
 * 700 ms, and since the palette is a static composition local, every frame of that rebuilt the whole
 * app: each song change was most of a second of full recompositions.
 */
@Composable
fun VerzaTheme(swatches: List<Color>, look: Look, font: String, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val first = remember { look.palette(swatches, dark, context) }
    val palette by produceState(first, swatches, dark, look) { value = withContext(Dispatchers.Default) { look.palette(swatches, dark, context) } }
    val face = context.graph.settings.font.flow.collectAsState(initial = font).value
    val t = remember(face, look) { if (face == "system" && look.ownFaces) look.type else Fonts.face(face, context).let { (text, display) -> look.type.inFace(text, display) } }
    // Material components (dialogs, menus, text buttons) take their colours and type from the look.
    val scheme = palette.scheme ?: (if (palette.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = palette.accent, onPrimary = palette.onAccent,
        background = palette.canvas, onBackground = palette.ink,
        surface = palette.canvas, onSurface = palette.ink, onSurfaceVariant = palette.inkMuted,
        surfaceContainerHigh = palette.cell, surfaceContainerHighest = palette.surfaceHigh,
        // Menus are drawn on surfaceContainer, which Material leaves lavender in light.
        surfaceContainer = if (palette.dark) palette.cell.compositeOver(palette.canvas) else palette.cell,
        surfaceTint = Color.Transparent,
        outline = palette.line,
    )
    val typography = look.scale?.takeIf { face == "system" } ?: androidx.compose.material3.Typography().copy(
        headlineSmall = t.section, titleLarge = t.headline.copy(fontSize = 20.sp, lineHeight = 25.sp), titleMedium = t.headline,
        bodyLarge = t.rowTitle, bodyMedium = t.body, bodySmall = t.small, labelLarge = t.headline,
    )
    val shapes = androidx.compose.material3.Shapes(
        extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(14.dp),
        large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp),
    )
    val still = com.verza.ui.kit.rememberStill()
    val inner: @Composable () -> Unit = { CompositionLocalProvider(LocalPalette provides palette, LocalLook provides look, LocalTypes provides t, content = content) }
    // A flat look is Material 3 Expressive's, its springier motion and Material's own shapes included.
    // One call either way, so switching looks doesn't rebuild the app under it.
    MaterialTheme(
        colorScheme = scheme,
        motionScheme = if (still) Still else if (look.flat) androidx.compose.material3.MotionScheme.expressive() else androidx.compose.material3.MotionScheme.standard(),
        shapes = if (look.flat) androidx.compose.material3.Shapes() else shapes,
        typography = typography,
        content = inner,
    )
}

/**
 * What sits by the playing cover (Now Playing, Lyrics): [palette] for Verza's own drawing and, when it
 * carries a Material scheme, for Material's components too, so a dialog there wears the cover's colours.
 */
@Composable
fun MediaTheme(palette: Palette, clearGlass: Boolean = false, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = palette.scheme ?: MaterialTheme.colorScheme) {
        CompositionLocalProvider(LocalPalette provides palette, com.verza.ui.kit.LocalClearGlass provides clearGlass, content = content)
    }

/** With animations off, Material's components move at once: no springs, and so no shape morphing either. */
private object Still : androidx.compose.material3.MotionScheme {
    override fun <T> defaultSpatialSpec(): androidx.compose.animation.core.FiniteAnimationSpec<T> = androidx.compose.animation.core.snap()
    override fun <T> fastSpatialSpec(): androidx.compose.animation.core.FiniteAnimationSpec<T> = androidx.compose.animation.core.snap()
    override fun <T> slowSpatialSpec(): androidx.compose.animation.core.FiniteAnimationSpec<T> = androidx.compose.animation.core.snap()
    override fun <T> defaultEffectsSpec(): androidx.compose.animation.core.FiniteAnimationSpec<T> = androidx.compose.animation.core.snap()
    override fun <T> fastEffectsSpec(): androidx.compose.animation.core.FiniteAnimationSpec<T> = androidx.compose.animation.core.snap()
    override fun <T> slowEffectsSpec(): androidx.compose.animation.core.FiniteAnimationSpec<T> = androidx.compose.animation.core.snap()
}
