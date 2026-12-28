package com.verza.ui.random

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.verza.Graph
import com.verza.data.Song
import com.verza.data.artAt
import com.verza.data.random.Genre
import com.verza.data.random.LANGS
import com.verza.data.random.Mix
import com.verza.data.random.Pick
import com.verza.graph
import com.verza.ui.kit.LocalShown
import com.verza.ui.kit.Word
import com.verza.ui.look.LocalLook
import com.verza.ui.theme.LocalPalette
import com.verza.ui.theme.Type
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** A pick on the page: its songs so far, more added as it's listened to or scrolled, and whether it's kept. */
@Stable
class Landed(val genre: Genre, first: List<Song>, val covers: Bitmap?) {
    /** Whose cover is where in [covers], sharp enough to fly from the wall to the list. */
    private val order = first.arts().take(8)
    fun piece(song: Song): Int? = order.indexOf(song.art).takeIf { it >= 0 && covers != null }
    val songs = mutableStateListOf<Song>().apply { addAll(first) }
    var saved by mutableStateOf(false)
    var saving by mutableStateOf(false)
    internal val asking = Mutex()
}

private fun List<Song>.arts() = filter(Mix::isSong).mapNotNull { it.art }.distinct()

/** A pick with its covers, ready to be landed on. */
class Ready(val pick: Pick, val covers: Bitmap?)

class RandomModel(private val graph: Graph) : ViewModel() {
    val genres get() = graph.random.genres
    val langs = graph.settings.randomLangs.flow.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    var landed by mutableStateOf<Landed?>(null)
        private set
    var choosing by mutableStateOf(false)

    private var ahead: Pair<List<String>, Deferred<Result<Ready>>>? = null

    /** The next pick and its covers, made while the last is looked at, so the button answers at once. */
    fun ready(langs: List<String> = this.langs.value ?: listOf("English")): Deferred<Result<Ready>> {
        ahead?.let { (l, d) -> if (l == langs && !(d.isCompleted && runCatching { d.getCompleted().isFailure }.getOrDefault(true))) return d }
        return viewModelScope.async {
            runCatching {
                val pick = graph.random.prepare(langs).await()
                // The list's own small ones too, so nothing is blank as the page opens.
                viewModelScope.launch { pick.songs.take(12).forEach { s -> s.art?.let { launch { picture(it, 226) } } } }
                val covers = pick.songs.arts()
                // The page would rather land without pictures than wait on them.
                Ready(pick, withTimeoutOrNull(4000) { strip(covers, 320) })
            }
        }.also { ahead = langs to it }
    }

    fun land(r: Ready) {
        landed = Landed(r.pick.genre, r.pick.songs, r.covers)
        ahead = null
        viewModelScope.launch { graph.random.taken(r.pick); ready() }
    }

    fun play(l: Landed, index: Int) {
        // What the queue asks for next: what the page has that it hasn't, or more of the genre.
        val queued = l.songs.mapTo(HashSet()) { it.id }
        graph.player.playEndless(l.songs.toList(), index, l) {
            (l.songs.filter { it.id !in queued }.ifEmpty { more(l) }).also { got -> got.forEach { queued += it.id } }
        }
    }

    /** Fifty more of the genre, on the page too. */
    suspend fun more(l: Landed): List<Song> {
        if (l.asking.isLocked) return l.asking.withLock { l.songs.takeLast(50) }
        return l.asking.withLock {
            runCatching { graph.random.more(l.genre) }.getOrDefault(emptyList()).also { l.songs += it }
        }
    }
    fun moreSoon(l: Landed) { if (!l.asking.isLocked) viewModelScope.launch { more(l) } }

    /** The first hundred songs as a playlist named after the genre. */
    fun save(l: Landed, done: (String) -> Unit) {
        if (l.saved || l.saving) return
        l.saving = true
        graph.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            repeat(3) { if (l.songs.size < 100) more(l) }
            val songs = l.songs.take(100)
            var name = l.genre.title
            var n = 1
            while (graph.library.playlistNamed(name) != null) name = "${l.genre.title} ${++n}"
            val id = graph.library.createPlaylist(name)
            for (s in songs) graph.library.addToPlaylist(id, s)
            l.saved = true
            l.saving = false
            done("Saved ${songs.size} songs as $name")
            graph.sync.flush()
        }
    }

    suspend fun picture(url: String, px: Int): Bitmap? = runCatching {
        SingletonImageLoader.get(graph.context).execute(ImageRequest.Builder(graph.context).data(artAt(url, px)).size(px).allowHardware(false).build()).image?.toBitmap()
    }.getOrNull()

    /** [urls]' first eight pictures side by side, each [px] square with its corners rounded, going round again if there are fewer. */
    suspend fun strip(urls: List<String>, px: Int): Bitmap? = coroutineScope {
        val got = urls.take(8).map { u -> async { picture(u, px) } }.awaitAll().filterNotNull()
        if (got.isEmpty()) return@coroutineScope null
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val out = Bitmap.createBitmap(px * 8, px, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (i in 0 until 8) {
                val b = got[i % got.size]
                val side = minOf(b.width, b.height)
                val at = RectF(px * i + 1f, 1f, px * (i + 1) - 1f, px - 1f)
                canvas.save()
                canvas.clipPath(android.graphics.Path().apply { addRoundRect(at, px * 0.1f, px * 0.1f, android.graphics.Path.Direction.CW) })
                canvas.drawBitmap(b, Rect((b.width - side) / 2, (b.height - side) / 2, (b.width + side) / 2, (b.height + side) / 2), at, paint)
                canvas.restore()
            }
            // Drawn smaller than it is as often as larger.
            out.apply { setHasMipMap(true); prepareToDraw() }
        }
    }
}

/**
 * Random: a press, and out comes a subgenre with a playlist that doesn't end. Each look has its own way
 * of getting there ([com.verza.ui.look.Look.Random]): Glass a drop of glass thrown over a wall of covers,
 * Expressive a shape that can't make up its mind.
 */
@Composable
fun RandomPage() {
    val graph = LocalContext.current.graph
    val m: RandomModel = viewModel(factory = viewModelFactory { initializer { RandomModel(graph) } })
    val langs by m.langs.collectAsState()
    val shown = LocalShown.current
    // The next pick is made as the page opens, and again when the languages change.
    LaunchedEffect(langs, shown) { if (shown) langs?.let { m.ready(it) } }
    LocalLook.current.Random(m)
    if (m.choosing) Languages(onDone = { m.choosing = false })
}

/** "English, Hindi and 2 more". */
fun langsLabel(langs: List<String>) = when {
    langs.size > 3 -> langs.take(2).joinToString(", ") + " and ${langs.size - 2} more"
    langs.size > 1 -> langs.dropLast(1).joinToString(", ") + " and " + langs.last()
    else -> langs.firstOrNull() ?: "English"
}

/** The languages Random picks from, one at least. */
@Composable
fun Languages(onDone: () -> Unit) {
    val graph = LocalContext.current.graph
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val now by graph.settings.randomLangs.flow.collectAsState(initial = null)
    val tick = com.verza.ui.kit.rememberTick(android.view.HapticFeedbackConstants.CLOCK_TICK)
    ModalBottomSheet(onDismissRequest = onDone, containerColor = p.scheme?.surfaceContainerLow ?: p.cell.compositeOver(p.canvas)) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp).navigationBarsPadding()) {
            Text("Languages", style = Type.Section, color = p.ink, modifier = Modifier.semantics { heading() })
            Text("Random picks from the ones you choose.", style = Type.RowSubtitle, color = p.inkMuted, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in LANGS) {
                    val on = now?.contains(l) == true
                    val toggle = {
                        tick()
                        val next = now.orEmpty().let { if (on) it - l else it + l }
                        if (next.isNotEmpty()) scope.launch { graph.settings.randomLangs.set(LANGS.filter { it in next }) }
                        Unit
                    }
                    if (LocalLook.current.flat) ToggleButton(on, { toggle() }) { Text(l) }
                    else androidx.compose.foundation.layout.Box(Modifier.semantics { selected = on }) { Word(l, if (on) p.accent else p.ink) { toggle() } }
                }
            }
            Word("Done", p.accent, Modifier.padding(top = 24.dp).fillMaxWidth(), onClick = onDone)
        }
    }
}

internal fun toast(context: android.content.Context, words: String) = Toast.makeText(context, words, Toast.LENGTH_SHORT).show()
internal const val OFFLINE = "Couldn't reach YouTube Music. Try again in a moment"

/** A name over one line or two, whichever lets it be bigger, and the size (px) it fits [width] at, no more than [max]. */
class Fit(val text: String, val px: Float)
internal fun fit(name: String, measurer: TextMeasurer, density: Density, style: TextStyle, width: Float, max: Float, two: Boolean = true): Fit {
    val at = with(density) { 100f.toSp() }
    fun of(text: String) = Fit(text, minOf(max, width / measurer.measure(text, style.copy(fontSize = at, lineHeight = at), softWrap = false).size.width * 100f))
    val one = of(name)
    val words = name.split(' ')
    if (!two || words.size < 2 || one.px > max * 0.8f) return one
    val halves = (1 until words.size).map { words.take(it).joinToString(" ") to words.drop(it).joinToString(" ") }.minBy { (a, b) -> maxOf(a.length, b.length) }
    return of("${halves.first}\n${halves.second}")
}
