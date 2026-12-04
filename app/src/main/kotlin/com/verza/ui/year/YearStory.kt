package com.verza.ui.year

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.verza.R
import com.verza.data.artAt
import com.verza.data.deep.Deep
import com.verza.data.deep.Scene
import com.verza.data.mixes.Taste
import com.verza.data.year.Year
import com.verza.graph
import com.verza.playback.Resolver
import com.verza.playback.placeholder
import com.verza.ui.kit.give
import com.verza.ui.kit.rememberStill
import com.verza.ui.nowplaying.CoverSpot
import com.verza.ui.nowplaying.DeepCover
import com.verza.ui.nowplaying.FlowingVivid
import com.verza.ui.nowplaying.brightness
import com.verza.ui.nowplaying.rememberTilt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Your year in music as a story, a slide at a time, each in its own colours flowing behind the fluted
 * glass, the year's faces in 3D in it and the song of the year playing under it: the desktop's
 * src/renderer/year.js, the same slides and words. A tap on the right goes on, on the left goes back;
 * held, it waits. Back closes it.
 */

/** The story's two faces, Collletttivo's, under the OFL: Sprat's condensed black for what it counts and names, Apfel Grotezk for what it says. */
internal object Faces {
    val Display = FontFamily(Font(R.font.sprat_condensed_black, FontWeight.Black))
    val Text = FontFamily(Font(R.font.apfel_grotezk, FontWeight.Normal), Font(R.font.apfel_grotezk_fett, FontWeight.Bold))
}

/** A slide's colours: a field and three pools of colour, its words', and an accent. The desktop's YC. */
internal class Colors(val g: List<Color>, val ink: Color, val accent: Color)

private fun c(vararg g: Long, ink: Long, accent: Long) = Colors(g.map { Color(it) }, Color(ink), Color(accent))
internal val YC = mapOf(
    "intro" to c(0xFF2A0B5E, 0xFF7B2CFF, 0xFFFF3D8B, 0xFFFF8A00, ink = 0xFFFFF7EE, accent = 0xFFFFE14D),
    "minutes" to c(0xFF03263A, 0xFF005F73, 0xFF0A9396, 0xFF1B4332, ink = 0xFFF2FFE6, accent = 0xFFC6FF3D),
    "genres" to c(0xFF3A0CA3, 0xFFFF2E63, 0xFFFF8FB1, 0xFF7209B7, ink = 0xFFFFF0F6, accent = 0xFFFFD23F),
    "artists" to c(0xFFFF9F1C, 0xFFFFD23F, 0xFFFF6B6B, 0xFFFFBF69, ink = 0xFF1B0B2E, accent = 0xFF5A189A),
    "songs" to c(0xFF0B3D91, 0xFF00BBF9, 0xFF00F5D4, 0xFF9B5DE5, ink = 0xFFF5FBFF, accent = 0xFFFEE440),
    "age" to c(0xFFF15BB5, 0xFFFEE440, 0xFFFF9E00, 0xFFC77DFF, ink = 0xFF1A0B2E, accent = 0xFF3A0CA3),
    "known" to c(0xFF1D0B4E, 0xFF3A86FF, 0xFF8338EC, 0xFFFF006E, ink = 0xFFFFFFFF, accent = 0xFFFFBE0B),
    "late" to c(0xFF020617, 0xFF1E3A8A, 0xFF312E81, 0xFF0EA5E9, ink = 0xFFE0F2FE, accent = 0xFFFDE68A),
    "morning" to c(0xFFFFB703, 0xFFFB8500, 0xFFFFD166, 0xFFFF6B6B, ink = 0xFF2B1100, accent = 0xFF9D0208),
    "afternoon" to c(0xFF48CAE4, 0xFF90E0EF, 0xFFFFD60A, 0xFF00B4D8, ink = 0xFF03045E, accent = 0xFFC1121F),
    "evening" to c(0xFF3C096C, 0xFFFF5400, 0xFFFF0054, 0xFF9D4EDD, ink = 0xFFFFF1E6, accent = 0xFFFFBD00),
    "explored" to c(0xFF073B4C, 0xFF06B38A, 0xFF118AB2, 0xFF0B6E4F, ink = 0xFFF0FFF9, accent = 0xFFFFD166),
    "type" to c(0xFFB8F400, 0xFF00F5D4, 0xFFFEE440, 0xFF9EF01A, ink = 0xFF10002B, accent = 0xFF5A189A),
    "summary" to c(0xFF10002B, 0xFF5A189A, 0xFFC77DFF, 0xFFFF4D6D, ink = 0xFFFFFFFF, accent = 0xFFFFE14D),
    "lists" to c(0xFF06142E, 0xFFFF3D7F, 0xFF2F6BFF, 0xFF00B39F, ink = 0xFFFFFFFF, accent = 0xFFFFE14D),
)

internal val TYPES = mapOf<String, Pair<String, (Year.Story) -> String>>(
    "devotee" to ("The Devotee" to { s -> "One artist ran through your whole year: ${s.sum.topArtists.first().name}." }),
    "replayer" to ("The Replayer" to { s -> "When you love a song, you play it again and again. ${s.sum.topSongs.first().title} got ${s.sum.topSongs.first().plays} plays." }),
    "explorer" to ("The Explorer" to { s -> "You're always after something new. You played ${num(s.sum.artistsCount)} artists this year." }),
    "nightowl" to ("The Night Owl" to { _ -> "Your best listening happens after dark." }),
    "timetraveller" to ("The Time Traveller" to { s -> "Your music is older than you are, maybe. Most of it came out around ${s.era?.year}." }),
    "tastemaker" to ("The Tastemaker" to { _ -> "You find artists before everyone else does." }),
    "allrounder" to ("The All-Rounder" to { _ -> "A bit of everything, all year long." }),
)

internal fun num(n: Int) = "%,d".format(n)
private fun pct(x: Double) = "${(x * 100).roundToInt()}%"
private fun people(n: Long) = when {
    n >= 1_000_000_000 -> "%.1f billion".format(n / 1e9).replace(".0 ", " ")
    n >= 1_000_000 -> "%.1f million".format(n / 1e6).replace(".0 ", " ")
    else -> num(n.toInt())
}

/** A slide: its colours (or a picture's), how long it stays (0: until left), and its words. */
private class Slide(val key: String, val ms: Long = 7000, val pic: Pic? = null, val content: @Composable SlideScope.() -> Unit)
/** A picture slide's picture: a song's cover, or an artist's photo. */
private class Pic(val url: String?, val round: Boolean = false)

/** What a slide's words draw with. */
private class SlideScope(val ink: Color, val accent: Color, val still: Boolean) {
    private val shade = if (ink.luminance() > 0.5f) Shadow(Color.Black.copy(alpha = 0.28f), Offset(0f, 4f), 28f) else null
    val eyebrow = TextStyle(fontFamily = Faces.Text, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = ink.copy(alpha = 0.88f), shadow = shade)
    val big = TextStyle(fontFamily = Faces.Display, fontWeight = FontWeight.Black, fontSize = 104.sp, lineHeight = 92.sp, letterSpacing = (-0.01).em, color = ink, shadow = shade)
    val title = TextStyle(fontFamily = Faces.Display, fontWeight = FontWeight.Black, fontSize = 50.sp, lineHeight = 50.sp, color = ink, shadow = shade)
    val unit = TextStyle(fontFamily = Faces.Display, fontWeight = FontWeight.Black, fontSize = 32.sp, lineHeight = 34.sp, color = ink, shadow = shade)
    val lead = TextStyle(fontFamily = Faces.Text, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.01).em, color = ink, shadow = shade)
    val note = TextStyle(fontFamily = Faces.Text, fontSize = 16.sp, lineHeight = 22.sp, color = ink.copy(alpha = 0.94f), shadow = shade)
    val row = TextStyle(fontFamily = Faces.Display, fontWeight = FontWeight.Black, fontSize = 22.sp, lineHeight = 26.sp, color = ink, shadow = shade)
}

/** Words that rise in, one after another, on a spring; at once with animations off. */
@Composable
private fun SlideScope.Rise(i: Int, content: @Composable () -> Unit) {
    val a = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { if (!still) { delay(i * 85L); a.animateTo(1f, give()) } }
    val d = LocalDensity.current.density
    Box(Modifier.graphicsLayer { alpha = a.value.coerceIn(0f, 1f); translationY = (1f - a.value) * 26f * d }) { content() }
}

@Composable
private fun SlideScope.Line(i: Int, text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Rise(i) { Text(text, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier) }

/** A number counting up to [to], quickly at first. */
@Composable
private fun SlideScope.Count(i: Int, to: Int, style: TextStyle, suffix: String = "") = Rise(i) {
    val n = remember { Animatable(if (still) to.toFloat() else 0f) }
    LaunchedEffect(Unit) { if (!still) n.animateTo(to.toFloat(), tween(1100, easing = com.verza.ui.kit.EaseOut)) }
    Row(verticalAlignment = Alignment.Bottom) {
        Text(num(n.value.roundToInt()), style = style)
        if (suffix.isNotEmpty()) Text(suffix, style = style.copy(fontSize = style.fontSize * 0.3f, lineHeight = style.lineHeight * 0.4f), modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
    }
}

/** Shares as bars that grow a little after the words. */
@Composable
private fun SlideScope.Bars(from: Int, rows: List<Pair<String, Double>>) = Column(Modifier.padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    rows.forEachIndexed { k, (label, share) ->
        Rise(from + k) {
            val w = remember { Animatable(if (still) 1f else 0f) }
            LaunchedEffect(Unit) { if (!still) { delay(300L + k * 70L); w.animateTo(1f, tween(900, easing = com.verza.ui.kit.EaseOut)) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = note.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(118.dp))
                Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(ink.copy(alpha = 0.18f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((share.toFloat() * w.value).coerceIn(0.03f, 1f)).clip(RoundedCornerShape(7.dp)).background(accent))
                }
                Text(pct(share), style = note.copy(fontWeight = FontWeight.Bold), modifier = Modifier.width(52.dp).padding(start = 10.dp))
            }
        }
    }
}

/** Five in a list: a big number, a picture, the name and how much. */
@Composable
private fun SlideScope.Top(rows: List<Triple<String?, String, String>>, subs: List<String?>, round: Boolean) = Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    rows.forEachIndexed { k, (art, name, value) ->
        Rise(1 + k) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${k + 1}", style = row.copy(fontSize = 24.sp), modifier = Modifier.width(34.dp))
                AsyncImage(art?.let { artAt(it, 144) }, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(52.dp).clip(if (round) CircleShape else RoundedCornerShape(10.dp)).background(ink.copy(alpha = 0.12f)))
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(name, style = row, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    subs.getOrNull(k)?.let { Text(it, style = note.copy(fontSize = 14.sp, lineHeight = 18.sp, color = ink.copy(alpha = 0.8f)), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Text(value, style = note.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp))
            }
        }
    }
}

/** The year's slides, from its numbers. Each says what it needs; one without it is left out. */
private fun slidesOf(s: Year.Story, saved: Map<String, Boolean>, onShare: () -> Unit, onPlayList: (YearList) -> Unit, onSaveList: (YearList) -> Unit, onAgain: () -> Unit): List<Slide> = buildList {
    val d = s.sum
    val a = d.topArtists.firstOrNull()
    val top = d.topSongs.firstOrNull()
    add(Slide("intro", 5200) { Line(0, "Your ${d.year}", big); Line(1, "Here's how your year sounded.", lead, Modifier.padding(top = 14.dp)) })
    add(Slide("minutes") {
        Line(0, "This year you listened for", eyebrow, Modifier.padding(bottom = 10.dp))
        Count(1, d.minutes, big.copy(color = accent))
        Line(2, "minutes", unit)
        val days = d.minutes / 1440.0
        Line(3, if (days >= 1) "That's ${if (days < 10) "%.1f".format(days).removeSuffix(".0") else days.roundToInt().toString()} days of music." else "That's ${max(1, d.minutes / 60)} hours of music.", lead, Modifier.padding(top = 14.dp))
        d.bigDay?.let { b -> Line(4, "Your biggest day was ${b.day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM"))}, with ${num(b.minutes)} minutes.", note, Modifier.padding(top = 14.dp)) }
    })
    s.genres?.takeIf { it.top.isNotEmpty() }?.let { g ->
        add(Slide("genres", 8000) {
            Line(0, "Your top genre", eyebrow, Modifier.padding(bottom = 10.dp))
            Line(1, Taste.displayName(g.genre), title, maxLines = 3)
            if (g.subGenre.isNotEmpty()) Line(2, "with a lot of ${g.subGenre}.", lead, Modifier.padding(top = 12.dp))
            Bars(3, g.top.map { Taste.displayName(it.first) to it.second })
        })
    }
    if (a != null) add(Slide("artist", pic = Pic(s.pictures[a.name.lowercase()] ?: a.art, round = true)) {
        Line(0, "Your top artist", eyebrow, Modifier.padding(bottom = 10.dp))
        Line(1, a.name, title, maxLines = 3)
        Line(2, "${num(a.minutes)} minutes together.", lead, Modifier.padding(top = 12.dp))
        Line(3, "You played ${if (a.songs == 1) "one of their songs" else "${num(a.songs)} of their songs"}, ${num(a.plays)} times in all.", note, Modifier.padding(top = 12.dp))
    })
    if (d.topArtists.size >= 3) add(Slide("artists", 8500) {
        Line(0, "Your top artists", eyebrow)
        Top(d.topArtists.take(5).map { Triple(s.pictures[it.name.lowercase()] ?: it.art, it.name, "${num(it.minutes)} min") }, emptyList(), round = true)
    })
    if (top != null) add(Slide("song", pic = Pic(top.art)) {
        Line(0, "Your song of the year", eyebrow, Modifier.padding(bottom = 10.dp))
        Line(1, top.title, title, maxLines = 3)
        Line(2, top.artist, lead, Modifier.padding(top = 10.dp))
        Line(3, (if (top.plays == 1) "You played it once" else "You played it ${num(top.plays)} times") + ", ${num(top.minutes)} minutes in all.", note, Modifier.padding(top = 12.dp))
    })
    if (d.topSongs.size >= 3) add(Slide("songs", 8500) {
        Line(0, "Your top songs", eyebrow)
        Top(d.topSongs.take(5).map { Triple(it.art, it.title, "${num(it.plays)} plays") }, d.topSongs.take(5).map { it.artist }, round = false)
    })
    s.era?.let { e ->
        add(Slide("age", 8500) {
            Line(0, "Your listening age", eyebrow, Modifier.padding(bottom = 10.dp))
            Count(1, e.age, big)
            Line(2, "Most of what you played came out around ${e.year}. That's the music people who are ${e.age} now grew up with.", lead, Modifier.padding(top = 12.dp))
            Bars(3, e.decades.map { "${it.first}s" to it.second })
            if (e.oldest <= e.year - 10) Line(8, "The oldest song you played came out in ${e.oldest}.", note, Modifier.padding(top = 14.dp))
        })
    }
    s.mainstream?.let { m ->
        add(Slide("known") {
            Line(0, "How well known your music is", eyebrow, Modifier.padding(bottom = 10.dp))
            Count(1, m.score, big, "/100")
            Line(2, when { m.score >= 70 -> "You love the songs everyone loves."; m.score >= 40 -> "Half hits, half hidden gems."; else -> "You find music before most people do." }, lead, Modifier.padding(top = 12.dp))
            m.niche?.let { (name, n) -> Line(3, "$name is the least known of your favourites, with ${people(n)} listeners a month on YouTube.", note, Modifier.padding(top = 12.dp)) }
        })
    }
    val (word, span) = when (d.daypart) { "late" -> "Night owl" to "after 10 pm"; "morning" -> "Early bird" to "before noon"; "afternoon" -> "Afternoons" to "between noon and 5 pm"; else -> "Evenings" to "between 5 and 10 pm" }
    add(Slide(d.daypart) {
        Line(0, "When you listen", eyebrow, Modifier.padding(bottom = 10.dp))
        Line(1, word, title)
        Line(2, "${pct(d.daypartShare)} of your music played $span.", lead, Modifier.padding(top = 12.dp))
        Rise(3) { Hours(d.hours, d.daypart) }
    })
    add(Slide("explored") {
        Line(0, "You explored", eyebrow, Modifier.padding(bottom = 10.dp))
        Count(1, d.artistsCount, big.copy(color = accent))
        Line(2, "artists", unit)
        Line(3, "and ${num(d.songsCount)} different songs.", lead, Modifier.padding(top = 12.dp))
        if (d.streak >= 3) Line(4, "Your longest run was ${d.streak} days in a row.", note, Modifier.padding(top = 12.dp))
        d.first?.let { f -> Line(5, "Your year started with ${f.title}" + (if (f.artist.isNotBlank()) " by ${f.artist}" else "") + ".", note, Modifier.padding(top = 10.dp)) }
    })
    val type = TYPES[s.type] ?: TYPES.getValue("allrounder")
    add(Slide("type") {
        Line(0, "Your listening type", eyebrow, Modifier.padding(bottom = 10.dp))
        Line(1, type.first, title)
        Line(2, type.second(s), lead, Modifier.padding(top = 12.dp))
    })
    add(Slide("summary", ms = 12_000) {
        Line(0, "Your ${d.year} in music", eyebrow, Modifier.padding(bottom = 14.dp))
        Rise(1) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Top artists", style = eyebrow, modifier = Modifier.padding(bottom = 6.dp))
                    d.topArtists.take(5).forEachIndexed { i, x -> Text("${i + 1}  ${x.name}", style = row.copy(fontSize = 15.sp, lineHeight = 22.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Column(Modifier.weight(1f)) {
                    Text("Top songs", style = eyebrow, modifier = Modifier.padding(bottom = 6.dp))
                    d.topSongs.take(5).forEachIndexed { i, x -> Text("${i + 1}  ${x.title}", style = row.copy(fontSize = 15.sp, lineHeight = 22.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        Rise(2) {
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f)) { Text("Minutes listened", style = eyebrow); Text(num(d.minutes), style = unit) }
                Column(Modifier.weight(1f)) {
                    Text(if (s.genres != null) "Top genre" else "Listening type", style = eyebrow)
                    Text(s.genres?.let { Taste.displayName(it.genre) } ?: type.first, style = unit, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Rise(3) { Box(Modifier.padding(top = 26.dp)) { Pill("Share your year", solid = true, icon = Icons.Rounded.Share, onClick = onShare) } }
    })
    // Last, the year to keep playing: its playlists, and the way to share it.
    val lists = yearLists(d)
    add(Slide("lists", ms = 0) {
        Line(0, "Your ${d.year} in playlists", eyebrow, Modifier.padding(bottom = 8.dp))
        Line(1, "Keep your year playing", title.copy(fontSize = 40.sp, lineHeight = 42.sp))
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            lists.forEachIndexed { i, l -> Rise(2 + i) { ListCard(l, saved[l.key] == true, { onPlayList(l) }, { onSaveList(l) }) } }
        }
        Rise(2 + lists.size) {
            Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("Share your year", solid = true, icon = Icons.Rounded.Share, onClick = onShare)
                Pill("Watch again", onClick = onAgain)
            }
        }
    })
}

/** A playlist as a card: four of its covers, its name, and keys to play it and to keep it. */
@Composable
private fun SlideScope.ListCard(l: YearList, saved: Boolean, onPlay: () -> Unit, onSave: () -> Unit) {
    val covers = l.songs.mapNotNull { it.art }.distinct().take(4).let { if (it.size < 4) it.take(1) else it }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(ink.copy(alpha = 0.12f)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(58.dp).clip(RoundedCornerShape(12.dp)).background(ink.copy(alpha = 0.14f))) {
            if (covers.size == 1) AsyncImage(artAt(covers[0], 160), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Column {
                for (r in 0..1) Row(Modifier.weight(1f)) {
                    for (k in 0..1) AsyncImage(artAt(covers[r * 2 + k], 96), null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(l.name, style = row.copy(fontSize = 19.sp, lineHeight = 21.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${l.songs.size} songs. ${l.about}", style = note.copy(fontSize = 13.sp, lineHeight = 17.sp, color = ink.copy(alpha = 0.86f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ListKey(Icons.Rounded.PlayArrow, "Play ${l.name}", solid = true, onClick = onPlay)
        Spacer(Modifier.width(6.dp))
        ListKey(if (saved) Icons.Rounded.Check else Icons.Rounded.Add, if (saved) "Saved" else "Save ${l.name} to your playlists", solid = false, onClick = onSave)
    }
}

@Composable
private fun SlideScope.ListKey(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, solid: Boolean, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).clip(CircleShape).background(if (solid) ink else ink.copy(alpha = 0.16f)).clickable(onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (solid) Color(0xFF10002B) else ink, modifier = Modifier.size(22.dp))
    }

@Composable
private fun SlideScope.Pill(text: String, solid: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) =
    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (solid) ink else ink.copy(alpha = 0.16f)).clickable(onClick = onClick).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val color = if (solid) Color(0xFF10002B) else ink
        if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.padding(end = 8.dp).size(18.dp))
        Text(text, style = TextStyle(fontFamily = Faces.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = color))
    }

/** The hours of the day as bars, the year's part of the day in the accent. */
@Composable
private fun SlideScope.Hours(hours: List<Int>, part: String) {
    val peak = max(1, hours.maxOrNull() ?: 1)
    fun inPart(h: Int) = when (part) { "late" -> h >= 22 || h <= 4; "morning" -> h in 5..11; "afternoon" -> h in 12..16; else -> h in 17..21 }
    Column(Modifier.padding(top = 24.dp)) {
        Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            hours.forEachIndexed { h, m ->
                val grow = remember { Animatable(if (still) 1f else 0f) }
                LaunchedEffect(Unit) { if (!still) { delay(380L + h * 22L); grow.animateTo(1f, give()) } }
                Box(Modifier.weight(1f).fillMaxHeight(max(0.02f, m.toFloat() / peak) * grow.value.coerceIn(0f, 1.1f))
                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                    .background(if (inPart(h)) accent else ink.copy(alpha = 0.32f)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (l in listOf("Midnight", "6 am", "Noon", "6 pm", "")) Text(l, style = note.copy(fontSize = 13.sp, lineHeight = 16.sp, color = ink.copy(alpha = 0.82f)))
        }
    }
}

/** A field of colour for the ground to flow: three soft pools on a fill (the desktop's yearPalette). */
private fun paletteBitmap(c: Colors): Bitmap {
    val n = 160
    val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(b)
    canvas.drawColor(c.g[0].toArgb())
    listOf(Triple(0.22f, 0.28f, 0.75f), Triple(0.8f, 0.35f, 0.7f), Triple(0.45f, 0.85f, 0.8f)).forEachIndexed { i, (x, y, r) ->
        val col = c.g[i + 1].toArgb()
        val paint = android.graphics.Paint().apply {
            shader = android.graphics.RadialGradient(x * n, y * n, r * n, col, col and 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, n.toFloat(), n.toFloat(), paint)
    }
    return b
}

/** The ground: the slide's colours (or its picture's) flowing behind fluted glass; before Android 13, the colours still. */
@Composable
private fun Ground(colors: Colors?, picture: Bitmap?) {
    val bitmap = remember(colors, picture) { picture ?: colors?.let(::paletteBitmap) }
    Crossfade(bitmap, animationSpec = tween(900, easing = com.verza.ui.kit.EaseInOut), label = "ground") { b ->
        when {
            b == null -> Box(Modifier.fillMaxSize().background(Color.Black))
            Build.VERSION.SDK_INT >= 33 -> FlowingVivid(b, Modifier.fillMaxSize())
            colors != null -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(colors.g)))
            else -> AsyncImage(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), alpha = 0.9f)
        }
    }
}

/** The song of the year from a third of the way in (often its chorus), easing in; out as the story goes. */
@Composable
private fun Music(song: Year.SongTotal?, on: Boolean, closing: Boolean) {
    val context = LocalContext.current
    val graph = context.graph
    val player = remember(song?.id) {
        song ?: return@remember null
        val upstream = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(graph.http))
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ResolvingDataSource.Factory(upstream, Resolver(graph))))
            .build().apply {
                setMediaItem(MediaItem.fromUri(placeholder(song.id, song.title, song.artist, 0)))
                repeatMode = Player.REPEAT_MODE_ONE
                volume = 0f
                var sought = false
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state != Player.STATE_READY || sought) return
                        sought = true
                        if (duration > 60_000) seekTo(minOf(duration / 3, duration - 40_000))
                    }
                })
                prepare()
                play()
            }
    }
    DisposableEffect(player) { onDispose { player?.release() } }
    val target = if (on && !closing) 0.8f else 0f
    LaunchedEffect(player, target) {
        val p = player ?: return@LaunchedEffect
        val from = p.volume
        val steps = if (target > from) 22 else 3
        for (i in 1..steps) { p.volume = from + (target - from) * i / steps; delay(if (target > from) 100 else 90) }
    }
}

/** The story, over everything. [onClose] once it has faded its music out. */
@Composable
fun YearStory(onClose: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val still = rememberStill()
    val year = remember { Year.shown() }
    var story by remember { mutableStateOf<Year.Story?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var sound by remember { mutableStateOf(true) }
    var closing by remember { mutableStateOf(false) }
    val close = { if (!closing) { closing = true; scope.launch { delay(300); onClose() } } }
    val shown by androidx.compose.animation.core.animateFloatAsState(if (closing) 0f else 1f, tween(250, easing = com.verza.ui.kit.EaseOut), label = "story")
    BackHandler(onBack = { close() })

    // What played before waits, and comes back after, unless the story started something of its own.
    val handedOver = remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val wasPlaying = graph.player.state.value.playing
        if (wasPlaying) graph.player.toggle()
        onDispose { if (wasPlaying && !handedOver.value && !graph.player.state.value.playing) graph.player.toggle() }
    }
    val peek = com.verza.ui.year.LocalYear.current.peek
    LaunchedEffect(Unit) {
        story = graph.year.story(year, 25_000)
        if (story == null) close()
    }
    Music(story?.sum?.topSongs?.firstOrNull() ?: peek?.topSongs?.firstOrNull(), sound, closing)

    val savedNote = remember { mutableStateOf<String?>(null) }
    val saved = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    var sharing by remember { mutableStateOf(false) }
    val slides = remember(story) {
        story?.let { s ->
            slidesOf(s, saved,
                onShare = { sharing = true },
                onPlayList = { l -> handedOver.value = true; graph.player.play(l.asSongs()); close() },
                onSaveList = { l -> scope.launch { savedNote.value = saveList(graph, l); saved[l.key] = true } },
                onAgain = { index = 0 })
        } ?: listOf(Slide("intro", ms = 0) {
            Line(0, "Your $year", big)
            Line(1, "Here's how your year sounded.", lead, Modifier.padding(top = 14.dp))
            Line(2, "Getting your year ready", note, Modifier.padding(top = 18.dp))
        })
    }
    val at = index.coerceIn(0, slides.lastIndex)
    val slide = slides[at]

    // Each slide's time, as the bar fills: paused, it waits where it is.
    val progress = remember { Animatable(0f) }
    var progressFor by remember { mutableIntStateOf(-1) }
    LaunchedEffect(at, slides, paused, sharing) {
        if (progressFor != at) { progress.snapTo(0f); progressFor = at }
        if (slide.ms <= 0 || paused || sharing) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * slide.ms).roundToInt().coerceAtLeast(1), easing = LinearEasing))
        if (at + 1 < slides.size) index = at + 1
    }

    // The slide's picture: shown flat at once, its colours behind it, and in 3D once its scene is made.
    val picUrl = slide.pic?.url?.let { artAt(it, 720) }
    val picture by produceState<Bitmap?>(null, picUrl) {
        value = null
        if (picUrl == null) return@produceState
        val request = ImageRequest.Builder(context).data(picUrl).size(96).allowHardware(false).build()
        value = SingletonImageLoader.get(context).execute(request).image?.toBitmap()
    }
    val deepOn by graph.settings.deepCovers.flow.collectAsState(initial = false)
    val modelReady = graph.deep.model.collectAsState().value == Deep.Model.Ready
    val scene by produceState<Scene?>(null, picUrl, deepOn, modelReady) {
        value = null
        if (picUrl != null && deepOn && modelReady && !still && Build.VERSION.SDK_INT >= 33) value = runCatching { graph.deep.scene(picUrl) }.getOrNull()
    }
    val colors = YC[slide.key]
    val picInk = picture?.let { if (brightness(it) > 0.55f) Color(0xFF111111) else Color.White }
    val ink = colors?.ink ?: picInk ?: Color.White
    val accent = colors?.accent ?: ink
    val spot = remember { CoverSpot() }

    Box(Modifier.fillMaxSize().background(Color.Black)
        .graphicsLayer { alpha = shown }
        .pointerInput(slides.size) {
            var press = 0
            var heldPress = -1
            detectTapGestures(
                onPress = {
                    val mine = ++press
                    val hold = scope.launch { delay(220); heldPress = mine; paused = true }
                    tryAwaitRelease()
                    hold.cancel()
                    if (heldPress == mine) paused = false
                },
                onTap = { o ->
                    if (heldPress == press || story == null) return@detectTapGestures
                    if (o.x < size.width * 0.3f) index = max(0, index - 1) else if (index + 1 < slides.size) index += 1
                },
            )
        }) {
        Ground(colors, if (colors == null) picture else null)
        val s = scene
        if (s != null && Build.VERSION.SDK_INT >= 33) {
            val tilt = rememberDrift(still)
            DeepCover(s, spot, dark = true, vivid = true, tilt = tilt)
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // How far through, a bar a slide.
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (story != null) slides.indices.forEach { k ->
                    Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(ink.copy(alpha = 0.28f))) {
                        val f = when { k < at -> 1f; k == at -> if (slide.ms == 0L) 1f else progress.value; else -> 0f }
                        Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(ink))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("VERZA", style = TextStyle(fontFamily = Faces.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 0.22.em, color = ink), modifier = Modifier.weight(1f))
                Key(if (sound) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff, if (sound) "Sound off" else "Sound on", ink) { sound = !sound }
                Key(Icons.Rounded.Close, "Close", ink) { close() }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val room = minOf(maxWidth - 56.dp, maxHeight * 0.42f)
                val scopeOf = SlideScope(ink, accent, still)
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    androidx.compose.runtime.key(at, story != null) {
                        slide.pic?.let { pic ->
                            Box(Modifier.padding(bottom = 26.dp).size(room).onGloballyPositioned { spot.rect = it.boundsInRoot() }) {
                                if (scene == null) AsyncImage(picUrl, null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(ink.copy(alpha = 0.1f)))
                            }
                        }
                        slide.content(scopeOf)
                        savedNote.value?.takeIf { slide.key == "lists" }?.let { Text(it, style = scopeOf.note, modifier = Modifier.padding(top = 12.dp)) }
                    }
                }
            }
        }
    }
    if (sharing) ShareSheet(year, story, onClose = { sharing = false })
}

@Composable
private fun Key(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, ink: Color, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(ink.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp))
        }
    }

/** The phone's tilt with a slow drift of its own, so a 3D face moves even when the phone is still; still with animations off. */
@Composable
private fun rememberDrift(still: Boolean): State<Offset> {
    val tilt = rememberTilt()
    var t by remember { mutableStateOf(0f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) withFrameNanos { now -> t = (now - start) / 1e9f }
    }
    return remember {
        derivedStateOf {
            val d = if (still) Offset.Zero else Offset(0.55f * sin(t / 1.1f), 0.32f * sin(t / 1.5f))
            Offset((tilt.value.x * 0.7f + d.x).coerceIn(-1f, 1f), (tilt.value.y * 0.7f + d.y).coerceIn(-1f, 1f))
        }
    }
}
