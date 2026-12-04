package com.verza.data.year

import android.content.Context
import com.verza.data.mixes.GenreRepository
import com.verza.data.mixes.PlayEventDao
import com.verza.data.mixes.Taste
import com.verza.data.youtube.Filter
import com.verza.data.youtube.YouTube
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

/**
 * A year's numbers ([Year.summarize]) and what comes from outside for them, as the desktop's year.js
 * asks it: the top artists' genres and the top songs' first release years from MusicBrainz (through
 * [genres], which keeps to its one request a second), and the top artists' monthly listeners from
 * YouTube Music's artist search. Answers are kept in year-cache.json, an "unknown" included, a failed
 * lookup never. Lookups run on [scope], so one under way when the story closes still lands for next time.
 */
class YearRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val dao: PlayEventDao,
    private val genres: GenreRepository,
    private val youtube: YouTube,
) {
    @Serializable
    private data class Cache(
        val released: MutableMap<String, Int> = mutableMapOf(),
        val audience: MutableMap<String, Long> = mutableMapOf(),
        /** Each artist's picture from the same search, for the story. */
        val pictures: MutableMap<String, String> = mutableMapOf(),
    )

    private class Lookups(val genres: Deferred<List<List<Taste.Tag>>>, val released: Deferred<List<Int>>, val audience: Deferred<List<Long>>)

    private val file = File(context.filesDir, "year-cache.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var cache: Cache? = null
    private val running = HashMap<Int, Lookups>()

    suspend fun summary(year: Int): Year.Summary = withContext(Dispatchers.IO) { Year.summarize(dao.playsWithSongs(), year) }

    /** Year [year], if there's enough of it to show; its lookups start meanwhile. */
    suspend fun peek(year: Int): Year.Summary? = summary(year).takeIf { it.enough }?.also { start(year, it) }

    /** Year [year] with its lookups, each waited on until [waitMs] from now; what isn't back is what the cache has. */
    suspend fun story(year: Int, waitMs: Long): Year.Story? {
        val sum = summary(year).takeIf { it.enough } ?: return null
        val job = start(year, sum)
        val until = System.currentTimeMillis() + waitMs
        suspend fun <T> by(d: Deferred<T>): T? = withTimeoutOrNull(maxOf(1L, until - System.currentTimeMillis())) { runCatching { d.await() }.getOrNull() }
        val g = by(job.genres)
        val r = by(job.released)
        val a = by(job.audience)
        val now = LocalDate.now().year
        val era = Year.eraOf(dated(sum), r ?: dated(sum).map { known { c -> c.released[it.id] } ?: 0 }, now)
        val mainstream = Year.mainstreamOf(sum.topArtists, a ?: sum.topArtists.map { known { c -> c.audience[it.name.lowercase()] } ?: 0 })
        val pictures = sum.topArtists.mapNotNull { x -> known { it.pictures[x.name.lowercase()] }?.let { x.name.lowercase() to it } }.toMap()
        return Year.Story(sum, Year.genresOf(lookedUp(sum), g.orEmpty()), era, mainstream, Year.typeOf(sum, era, mainstream, now), g != null && r != null && a != null, pictures)
    }

    private fun lookedUp(sum: Year.Summary) = sum.topArtists.take(ARTISTS_LOOKED_UP)
    /** By listening time: the songs that make up most of the year. */
    private fun dated(sum: Year.Summary) = sum.topSongs.sortedByDescending { it.minutes }.take(SONGS_DATED)

    private suspend fun start(year: Int, sum: Year.Summary): Lookups = lock.withLock {
        running[year]?.takeIf { !(it.genres.isCompleted && it.released.isCompleted && it.audience.isCompleted) } ?: Lookups(
            genres = scope.async { lookedUp(sum).map { genres.tagsFor(it.name)?.genres.orEmpty() } },
            // One after another anyway: MusicBrainz takes a request a second.
            released = scope.async { val now = LocalDate.now().year; dated(sum).map { released(it, now) } },
            audience = scope.async { sum.topArtists.map { audience(it.name) } },
        ).also { running[year] = it }
    }

    private suspend fun released(t: Year.SongTotal, now: Int): Int {
        known { it.released[t.id] }?.let { return it }
        val title = Year.baseTitle(t.title)
        val artist = Taste.cleanArtist(t.artist)
        if (title.isBlank() || artist.isBlank()) return 0
        val y = genres.firstReleased(title, artist, now) ?: return 0   // couldn't be asked: not kept
        keep { it.released[t.id] = y }
        return y
    }

    /** How many listen to [name] in a month on YouTube Music; -1 for no artist of that name there. */
    private suspend fun audience(name: String): Long {
        val k = name.lowercase()
        known { it.audience[k] }?.let { return it }
        val found = runCatching { youtube.search(name, Filter.ARTISTS) }.getOrNull() ?: return 0
        val hit = found.firstOrNull { it.page != null && Year.norm(it.title) == Year.norm(name) }
        val n = hit?.let { Year.audienceIn(it.subtitle) }?.takeIf { it > 0 } ?: -1L
        keep { it.audience[k] = n; hit?.art?.let { art -> it.pictures[k] = art } }
        return n
    }

    // The lookups run side by side, so the cache is read and changed under one lock.
    private fun cached(): Cache = cache ?: runCatching { json.decodeFromString<Cache>(file.readText()) }.getOrElse { Cache() }.also { cache = it }

    @Synchronized
    private fun <T> known(read: (Cache) -> T): T = read(cached())

    @Synchronized
    private fun keep(change: (Cache) -> Unit) {
        val c = cached()
        change(c)
        runCatching { file.writeText(json.encodeToString(c)) }
    }

    private companion object {
        const val ARTISTS_LOOKED_UP = 6
        const val SONGS_DATED = 15
    }
}
