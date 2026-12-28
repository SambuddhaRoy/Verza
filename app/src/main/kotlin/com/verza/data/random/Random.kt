package com.verza.data.random

import android.content.Context
import com.verza.data.JsonSetting
import com.verza.data.Song
import com.verza.data.youtube.Filter
import com.verza.data.youtube.TAKES
import com.verza.data.youtube.YouTube
import com.verza.data.youtube.plain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random as Chance

/**
 * A subgenre: its language, the colour and shape it wears, a search that finds its playlists ([q]), a few
 * that were checked to be what they say ([lists]), and covers for the wall ([covers], without a size).
 */
@Serializable
data class Genre(
    val name: String, val lang: String,
    val hue: Int = 0, val shape: String = "", val q: String = name,
    val lists: List<String> = emptyList(), val covers: List<String> = emptyList(),
) {
    val title: String get() = name.replaceFirstChar { it.titlecase() }
}

/** What the button gives: a genre and its first songs. */
data class Pick(val genre: Genre, val songs: List<Song>)

val LANGS = listOf("English", "Hindi", "Punjabi", "Tamil", "Telugu", "Spanish", "Portuguese", "French", "Korean", "Japanese")

/** What's random about Random, and nothing else: the desktop's random.js has the same rules, and its test-random.cjs the same cases as RandomTest. */
object Mix {
    /**
     * The next genre: a language of the ones asked for, each as likely, then one of its genres. The ones
     * that came up last ([recent], oldest first) wait until most of that language's others have had a turn.
     */
    fun pick(genres: List<Genre>, langs: List<String>, recent: List<String>, by: Chance = Chance): Genre {
        val lang = LANGS.filter { l -> l in langs && genres.any { it.lang == l } }.ifEmpty { listOf("English") }.random(by)
        val all = genres.filter { it.lang == lang }
        val names = all.mapTo(HashSet()) { it.name }
        val wait = recent.filter { it in names }.takeLast((all.size * 0.75).toInt()).toSet()
        return all.filter { it.name !in wait }.random(by)
    }

    /** A song from YouTube Music's catalogue, by its cover; an upload wears a frame of its video. */
    fun isSong(s: Song) = s.art?.let { "googleusercontent" in it || "ggpht" in it } == true && s.artist != "Unknown artist"

    /** Playlists of a genre that are something else first. */
    val OFF = Regex("""christian|christmas|gospel|\bAI\b|type beat|karaoke|instrumental""", RegexOption.IGNORE_CASE)

    private val Bracket = Regex("""\s*[(\[].*$""")
    private fun nameOf(s: Song) = plain(s.title).replace(Bracket, "").trim() + "\u0000" + plain(s.artist).split(',', '&').first().trim()

    /**
     * [n] songs from [lists], a song from each in turn, none in [skip]. Not twice the same song, not one
     * artist close after itself or more than three times, nothing too short or as long as an album. Uploads
     * fill in only when there are too few songs.
     */
    fun mix(lists: List<List<Song>>, skip: Set<String>, n: Int, by: Chance = Chance): List<Song> {
        fun ok(s: Song) = s.id !in skip && !TAKES.containsMatchIn(s.title) && (s.durationMs == 0L || s.durationMs in 60_000..900_000)
        val out = ArrayList<Song>()
        val names = HashSet<String>()
        val times = HashMap<String, Int>()
        fun who(s: Song) = if (s.artist == "Unknown artist") "" else plain(s.artist)
        fun take(pools: List<MutableList<Song>>, most: Int, apart: Int) {
            var left = true
            while (left && out.size < n) {
                left = false
                for (pool in pools) {
                    if (out.size >= n) break
                    val at = pool.indexOfFirst { s ->
                        val a = who(s)
                        nameOf(s) !in names && (a.isEmpty() || ((times[a] ?: 0) < most && out.takeLast(apart).none { who(it) == a }))
                    }
                    if (at < 0) continue
                    val s = pool.removeAt(at)
                    names += nameOf(s); times.merge(who(s), 1, Int::plus); out += s; left = true
                }
            }
        }
        val songs = lists.map { l -> l.filter { ok(it) && isSong(it) }.shuffled(by).toMutableList() }
        take(songs, 3, 3)
        if (out.size < n) take(songs, Int.MAX_VALUE, 1)
        if (out.size < n) take(lists.map { l -> l.filter { ok(it) && !isSong(it) }.shuffled(by).toMutableList() }, 3, 1)
        return out
    }
}

/**
 * Random: a subgenre by chance, and an endless playlist of it, mixed from playlists people made for that
 * genre. assets/random-genres.json has the genres of each language; once a genre's own playlists run out, a
 * search finds more, and after those, the radios of its songs.
 */
class Random(
    private val context: Context,
    private val scope: CoroutineScope,
    private val youtube: YouTube,
    /** The genres that came up, oldest first, and every song given (5000), so neither comes back soon. */
    private val recent: JsonSetting<List<String>>,
    private val given: JsonSetting<List<String>>,
) {
    val genres: List<Genre> by lazy {
        context.assets.open("random-genres.json").bufferedReader().use { Json { ignoreUnknownKeys = true }.decodeFromString<List<Genre>>(it.readText()) }
    }

    /** A genre as far as it's been gone through. */
    private class Open(val genre: Genre) {
        val queue = genre.lists.shuffled().toMutableList()
        val lists = ArrayList<List<Song>>()
        val radios = ArrayList<List<Song>>()
        val given = HashSet<String>()
        var searched = false
        val turn = Mutex()
    }

    private val open = java.util.concurrent.ConcurrentHashMap<String, Open>()

    /** More to pick from: three of the checked playlists, then of a search's, then three songs' radios. False once there's nothing. */
    private suspend fun widen(o: Open): Boolean = coroutineScope {
        if (o.queue.isEmpty() && !o.searched) {
            o.searched = true
            val found = attempt { youtube.search(o.genre.q, Filter.PLAYLISTS) }
            if (o.lists.isEmpty()) found.getOrThrow()
            o.queue += found.getOrDefault(emptyList()).filterNot { Mix.OFF.containsMatchIn(it.title) }.mapNotNull { it.page?.removePrefix("VL") }.take(15).filter { it !in o.genre.lists }
        }
        val ids = o.queue.take(3)
        repeat(ids.size) { o.queue.removeAt(0) }
        // Only a playlist's songs lend their radio, not another radio's, or it would drift out of the genre.
        val seeds = if (ids.isNotEmpty()) emptyList() else o.lists.flatten().filter(Mix::isSong).shuffled().take(3)
        val got = (ids.map { async { attempt { youtube.playlistSongs(it) } } } + seeds.map { async { attempt { youtube.radio(it.id) } } }).awaitAll()
        if (got.isEmpty()) return@coroutineScope false
        (if (ids.isNotEmpty()) o.lists else o.radios) += got.mapNotNull { it.getOrNull()?.takeIf(List<Song>::isNotEmpty) }
        if (o.lists.isEmpty() && o.queue.isEmpty() && o.searched) throw got.firstNotNullOfOrNull { it.exceptionOrNull() } ?: IOException("nothing found")
        true
    }

    private inline fun <T> attempt(block: () -> T): Result<T> = runCatching(block).onFailure { if (it is CancellationException) throw it }

    /** The next [n] songs of a genre. */
    private suspend fun next(o: Open, n: Int): List<Song> = o.turn.withLock {
        val before = given.get().toSet()
        var songs = emptyList<Song>()
        for (i in 0 until 7) {
            songs = Mix.mix(o.lists + o.radios, before + o.given, n)
            // The first six playlists should give songs, not uploads; past that, either will do.
            if ((if (i < 2) songs.count(Mix::isSong) else songs.size) >= n || !widen(o)) break
        }
        // Most of it heard on other days: those again, before going elsewhere.
        if (songs.size < n) songs = songs + Mix.mix(o.lists + o.radios, o.given + songs.map { it.id }, n - songs.size)
        o.given += songs.map { it.id }
        songs
    }

    private suspend fun remember(songs: List<Song>) {
        val ids = songs.map { it.id }
        val now = ids.toSet()
        given.set((given.get().filterNot { it in now } + ids).takeLast(5000))
    }

    private var ahead: Pair<Set<String>, Deferred<Pick>>? = null

    /** The next pick, songs and all, made while the last one is looked at, so the button answers at once. */
    @Synchronized
    fun prepare(langs: List<String>): Deferred<Pick> {
        val key = langs.toSet()
        ahead?.let { (k, d) -> if (k == key && !(d.isCompleted && d.getCompletionExceptionOrNull() != null)) return d }
        // A failure is the caller's to show, not the process's to die of.
        val made = scope.async(kotlinx.coroutines.SupervisorJob()) {
            var failed: Throwable? = null
            repeat(3) {
                val genre = Mix.pick(genres, langs, recent.get())
                val got = attempt { next(Open(genre).also { o -> open[genre.name] = o }, 50) }
                got.getOrNull()?.takeIf { it.size >= 20 }?.let { return@async Pick(genre, it) }
                failed = got.exceptionOrNull() ?: failed
                if (failed is YouTube.Busy) throw failed!!
                recent.set(recent.get() - genre.name + genre.name)
            }
            throw failed ?: IOException("nothing found")
        }
        ahead = key to made
        return made
    }

    /** [pick] is the one shown now: it waits its turn from here on, and the next can be made. */
    suspend fun taken(pick: Pick) {
        synchronized(this) { ahead = null }
        recent.set((recent.get() - pick.genre.name + pick.genre.name).takeLast(genres.size))
        remember(pick.songs)
    }

    /** [n] more of [genre]'s songs, none given before while there are others. */
    suspend fun more(genre: Genre, n: Int = 50): List<Song> = next(open.getOrPut(genre.name) { Open(genre) }, n).also { remember(it) }
}
