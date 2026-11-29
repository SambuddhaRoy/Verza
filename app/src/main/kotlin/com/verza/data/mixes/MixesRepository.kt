package com.verza.data.mixes

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Calendar

// ── Curated mix model ────────────────────────────────────────────────────────

enum class MixKind { DAYLIST, DISCOVER, RELEASE_RADAR, GENRE, VIBE, LISTENBRAINZ, SPOTIFY, BECAUSE }

/**
 * A Verza-curated playlist generated *on device* from the user's own play history plus YouTube's
 * radio / artist data — no backend, no tracking. [items] are [HomeItem]s so a mix can mix playable
 * songs (Daylist, Discover) and browseable release cards (Release Radar) and reuse the standard
 * row + open routing.
 */
@Serializable
data class CuratedMix(
    val id: String,
    val kind: MixKind,
    val title: String,
    val subtitle: String,
    val items: List<HomeItem>,
    val generatedAt: Long,
    /** "Because you listened to" whom, for that kind. */
    val artist: String? = null,
)

private val Context.mixesStore by preferencesDataStore(name = "verza_mixes")

/**
 * Generates and caches Verza's on-device curated mixes (Daylist, Discover, Release Radar). Mixes are
 * regenerated only when stale (Daylist when the daypart turns or after a few hours; the others
 * weekly) and persisted so a cold start reuses them instead of re-hitting the network. Generation
 * runs in the background on the application scope; [mixes] updates as results land.
 */
class MixesRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val dao: PlayEventDao,
    private val music: MusicRepository,
    private val genres: GenreRepository,
    private val prefs: PreferencesRepository,
    private val listenBrainz: ListenBrainzRepository,
    private val spotify: SpotifyMixes,
    private val homes: HomeSync,
    private val cookie: StateFlow<String?>,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    // v3: Release radar is songs now (as the desktop's, so the two can share it), and "because you
    // listened to" is made here. A new key makes them straight away.
    private val mixesKey = stringPreferencesKey("curated_mixes_v3")
    private val attemptKey = androidx.datastore.preferences.core.longPreferencesKey("curated_mixes_attempt_v3")

    // The account's Home (HomeSync), kept so a cold start shows the one last read.
    private val sharedKey = stringPreferencesKey("shared_home_v1")
    private val _shared = MutableStateFlow<HomeSync.Home?>(null)
    private val pullLock = Mutex()
    private val shareLock = Mutex()
    private var pulledAt = 0L
    /** The last read of the account worked: only then is sharing safe (it deletes the Home it read). */
    private var pulledOk = false
    private val signedIn get() = !cookie.value.isNullOrBlank()

    // ListenBrainz mixes are kept apart: they come from another service on their own schedule, and
    // connecting or disconnecting must not wait on, or be undone by, a regeneration of the others.
    private val lbKey = stringPreferencesKey("listenbrainz_mixes_v2")
    private val lbLock = Mutex()

    // Spotify playlists followed by link, apart for the same reason. First on the shelf: the listener
    // chose them.
    private val spKey = stringPreferencesKey("spotify_mixes_v1")
    private val spLock = Mutex()

    private val _mixes = MutableStateFlow<List<CuratedMix>>(emptyList())
    private val _lb = MutableStateFlow<List<CuratedMix>>(emptyList())
    private val _sp = MutableStateFlow<List<CuratedMix>>(emptyList())

    /** Home's mixes: this phone's, and signed in, the account's, each the newest made anywhere. */
    private val all: StateFlow<List<CuratedMix>> = combine(_mixes, _lb, _sp, _shared, cookie) { own, lb, sp, shared, c ->
        if (c.isNullOrBlank()) sp + own + lb else HomeSync.merge(sp + own + lb, shared, System.currentTimeMillis())
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** "Made for you". */
    val mixes: StateFlow<List<CuratedMix>> = all.map { l -> l.filter { it.kind != MixKind.BECAUSE } }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** "Because you listened to", shelves of their own. */
    val because: StateFlow<List<CuratedMix>> = all.map { l -> l.filter { it.kind == MixKind.BECAUSE } }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The Spotify mixes alone, for Settings to name what's followed. */
    val spotifyMixes: StateFlow<List<CuratedMix>> = _sp

    init {
        scope.launch {
            _shared.value = runCatching { context.mixesStore.data.first()[sharedKey]?.let { json.decodeFromString<HomeSync.Home>(it) } }.getOrNull()
            _mixes.value = loadCached()
            refresh()
        }
        scope.launch {
            _lb.value = loadCached(lbKey)
            refreshListenBrainz()
        }
        scope.launch {
            _sp.value = loadCached(spKey)
            refreshSpotify()
        }
    }

    fun getMix(id: String): CuratedMix? = all.value.firstOrNull { it.id == id } ?: (_sp.value + _mixes.value + _lb.value).firstOrNull { it.id == id }

    /**
     * The account's Home, read at most every five minutes (or now, [force]): another device's newer
     * mixes show here, and aren't made again here. Home calls it when it opens.
     */
    suspend fun pull(force: Boolean = false) = pullLock.withLock {
        if (!signedIn || (!force && System.currentTimeMillis() - pulledAt < 5 * 60_000L)) return@withLock
        runCatching { homes.read() }
            .onSuccess { home ->
                pulledAt = System.currentTimeMillis(); pulledOk = true
                _shared.value = home
                runCatching { context.mixesStore.edit { if (home == null) it.remove(sharedKey) else it[sharedKey] = json.encodeToString(home) } }
            }
            .onFailure { pulledOk = false }
    }

    /** Shares Home when this phone has a mix the account doesn't, or a newer one. */
    private suspend fun share() = shareLock.withLock {
        if (!signedIn || !pulledOk) return@withLock
        val shared = _shared.value
        val merged = HomeSync.merge(_sp.value + _mixes.value + _lb.value, shared, System.currentTimeMillis())
        if (!HomeSync.hasNews(merged, shared)) return@withLock
        val home = runCatching { homes.share(merged) }.getOrNull() ?: return@withLock
        _shared.value = home
        runCatching { context.mixesStore.edit { it[sharedKey] = json.encodeToString(home) } }
    }

    /** A forced rebuild of the Spotify mixes, after one is followed or dropped. */
    fun rebuildSpotify() = scope.launch { refreshSpotify(force = true) }

    /**
     * Rebuilds the Spotify mixes when stale, or always with [force]. One that can't be fetched keeps
     * its last build, so Home doesn't lose it to a bad connection.
     */
    suspend fun refreshSpotify(force: Boolean = false) = spLock.withLock {
        val ids = prefs.spotifyLinks.get().lines().map { it.trim() }.filter { it.isNotEmpty() }
        val cached = _sp.value.associateBy { it.id }
        if (!force && ids.all { id -> cached["sp_$id"]?.let { !isStale(it) } == true } && cached.size == ids.size) return@withLock
        val next = ids.mapNotNull { id ->
            val old = listOfNotNull(cached["sp_$id"], sharedMix("sp_$id")).maxByOrNull { it.generatedAt }
            if (!force && old != null && !isStale(old)) return@mapNotNull old
            val list = runCatching { spotify.fetch(id) }.getOrNull() ?: return@mapNotNull old
            val items = listenBrainz.matched(list.pairs)
            if (items.isEmpty()) old
            else CuratedMix("sp_$id", MixKind.SPOTIFY, list.name, "From Spotify", items, System.currentTimeMillis())
        }
        _sp.value = next
        persist(next, spKey)
        share()
    }

    /** A forced rebuild on the app's own scope, so leaving Settings mid-build does not cancel it. */
    fun rebuildListenBrainz() = scope.launch { refreshListenBrainz(force = true) }

    /**
     * Rebuilds the ListenBrainz mixes when they are stale, or always with [force] (a new username).
     * A failed rebuild keeps the old ones rather than emptying the shelf.
     */
    suspend fun refreshListenBrainz(force: Boolean = false) = lbLock.withLock {
        val user = prefs.listenBrainzUserFlow.first()
        val cached = _lb.value
        val next = when {
            user.isBlank() -> emptyList()
            !force && cached.isNotEmpty() && cached.none(::isStale) -> return@withLock
            else -> listenBrainz.mixes(user).ifEmpty { if (force) emptyList() else cached }
        }
        _lb.value = next
        persist(next, lbKey)
        share()
    }

    /**
     * Regenerates any stale mix (keeping the fresh ones) and persists the result.
     *
     * A generator returns null when there is not enough listening history to build from, and
     * listOfNotNull drops it — so nothing was written to say the attempt happened, and every single
     * launch re-ran the whole generation, network calls included, for exactly the users who had the
     * least to gain from it. A missing mix is now retried on a cooldown rather than immediately.
     */
    suspend fun refresh() {
        pull()
        // Each mix, the newest made: here, or on another device signed in to the same account.
        val current = (_mixes.value + _shared.value?.mixes.orEmpty()).groupBy { it.id }.mapValues { (_, l) -> l.maxBy { it.generatedAt } }
        val sinceAttempt = System.currentTimeMillis() - lastAttemptAt()
        val retryMissing = sinceAttempt > MISSING_RETRY_MS

        suspend fun regenerate(id: String, generate: suspend () -> CuratedMix?): CuratedMix? {
            val cached = current[id]
            if (cached != null && !isStale(cached)) return cached
            // Stale is always worth redoing; absent only once the cooldown is up.
            if (cached == null && !retryMissing) return null
            return generate()
        }

        coroutineScope {
            val daylist = async { regenerate("daylist") { generateDaylist() } }
            val discover = async { regenerate("discover") { generateDiscover() } }
            val radar = async { regenerate("release") { generateReleaseRadar() } }
            // Genre and vibe mixes are generated together, since they share one set of lookups, and
            // how many there are depends on the listener. Kept if a regeneration comes back empty
            // (offline, MusicBrainz down) rather than disappearing.
            val cachedTaste = current.values.filter { it.kind == MixKind.GENRE || it.kind == MixKind.VIBE }
            val taste = async {
                when {
                    cachedTaste.isNotEmpty() && cachedTaste.none(::isStale) -> cachedTaste
                    cachedTaste.isEmpty() && !retryMissing -> emptyList()
                    else -> generateTasteMixes().ifEmpty { cachedTaste }
                }
            }
            val cachedBecause = listOf("because", "because2").mapNotNull { current[it] }
            val because = async {
                when {
                    cachedBecause.isNotEmpty() && cachedBecause.none(::isStale) -> cachedBecause
                    cachedBecause.isEmpty() && !retryMissing -> emptyList()
                    else -> generateBecause().ifEmpty { cachedBecause }
                }
            }
            val list = listOfNotNull(daylist.await(), discover.await(), radar.await()) + taste.await() + because.await()
            _mixes.value = list
            persist(list)
            if (retryMissing) recordAttempt()
        }
        share()
    }

    /**
     * "Because you listened to": for the two artists played most in the last fortnight, YouTube's radio
     * from the song of theirs listened to longest, without that artist's own songs (neighbours, not more
     * of the same), and each song once across the two. The desktop makes these the same way.
     */
    private suspend fun generateBecause(): List<CuratedMix> {
        val now = System.currentTimeMillis()
        val seeds = HomeShelves.from(dao.playsWithSongs(), now).seeds.filter { isStreamable(it.songId) }
        val seen = HashSet<String>()
        return seeds.mapIndexedNotNull { i, seed ->
            val name = seed.artist.lowercase()
            val songs = music.radio(seed.songId).getOrDefault(emptyList())
                .filter { it.id != seed.songId && isStreamable(it.id) && !it.artist.lowercase().contains(name) }
                .filter { seen.add(com.verza.data.SameSong.key(it.title, it.artist)) }
                .take(20).map { it.toHomeSong() }
            if (songs.size < HomeShelves.MIN_SONGS) null
            else CuratedMix(if (i == 0) "because" else "because2", MixKind.BECAUSE, "More like ${seed.artist}", "Because you listened to ${seed.artist}", songs, now, seed.artist)
        }
    }

    // ── Generators ────────────────────────────────────────────────────────────

    /** Daylist: the songs you favour in the current part of the day, expanded with a radio mix. */
    private suspend fun generateDaylist(): CuratedMix? {
        val (hours, label) = currentDaypart()
        var seeds = dao.topSongsInHours(hours, 8).filter { isStreamable(it.id) }
        if (seeds.isEmpty()) seeds = dao.topSongsOnce(8).filter { isStreamable(it.id) }
        if (seeds.isEmpty()) return null

        // The daypart's favourites first, then radio from up to three of them by different artists,
        // blended by how much each is played. Only the top seed's radio was used before, so one song
        // decided the whole mix.
        val radioSeeds = seeds.distinctBy { Taste.cleanArtist(it.artist).lowercase() }.take(3)
        val radios = coroutineScope {
            radioSeeds.map { seed ->
                async {
                    music.radio(seed.id).getOrDefault(emptyList()).drop(1)
                        .filter { isStreamable(it.id) }
                        .map { it.toHomeSong() } to seed.totalMs.toDouble()
                }
            }.map { it.await() }
        }
        val list = (seeds.map { it.toHomeSong() } + Taste.blend(radios, limit = 40) { it.videoId })
            .distinctBy { it.videoId }
            .take(40)
        if (list.size < 5) return null
        return CuratedMix(
            id = "daylist",
            kind = MixKind.DAYLIST,
            title = label,
            subtitle = "Songs for your ${label.lowercase()}",
            items = list,
            generatedAt = System.currentTimeMillis(),
        )
    }

    /** Discover: radio seeded from your most-listened tracks, minus anything you've already heard. */
    private suspend fun generateDiscover(): CuratedMix? {
        // One seed per favourite artist, so a single band cannot fill it. The loop used to stop once
        // the first seed's radio had filled the mix, which meant the other four were never asked.
        val loved = favouriteArtists().take(5)
        if (loved.size < 2) return null
        val heard = dao.playedSongIds().toHashSet()
        val radios = coroutineScope {
            loved.map { artist ->
                async {
                    music.radio(artist.songs.first().id).getOrDefault(emptyList()).drop(1)
                        .filter { isStreamable(it.id) && it.id !in heard }
                        .map { it.toHomeSong() } to artist.score
                }
            }.map { it.await() }
        }
        val list = Taste.blend(radios, limit = 30) { it.videoId }
        if (list.size < 8) return null
        return CuratedMix(
            id = "discover",
            kind = MixKind.DISCOVER,
            title = "Discover weekly",
            subtitle = "New songs picked from what you like",
            items = list,
            generatedAt = System.currentTimeMillis(),
        )
    }

    /** Release radar: the newest singles/albums from the artists you follow (or, if signed out, play most). */
    private suspend fun generateReleaseRadar(): CuratedMix? {
        val followed = music.subscribedArtists().getOrDefault(emptyList())
            .filter { it.browseId?.startsWith("UC") == true }
        val artists: List<HomeItem> = if (followed.isNotEmpty()) {
            followed.take(6)
        } else {
            dao.topArtistsOnce(6).mapNotNull { a ->
                music.searchItems(a.artist, SearchFilter.ARTISTS).getOrDefault(emptyList())
                    .firstOrNull { it.browseId?.startsWith("UC") == true }
            }
        }
        if (artists.isEmpty()) return null

        val out = LinkedHashMap<String, HomeItem>()
        for (artist in artists) {
            val bid = artist.browseId ?: continue
            val detail = music.artistPage(bid).getOrNull() ?: continue
            detail.sections
                .filter { sec -> RELEASE_SHELVES.any { sec.title.contains(it, ignoreCase = true) } }
                .flatMap { it.items }
                .filter { it.browseId != null || it.playlistId != null }
                .take(3)
                .forEach { rel -> out.putIfAbsent(rel.browseId ?: rel.playlistId!!, rel) }
            if (out.size >= 24) break
        }
        // Songs, not covers: three from each new release, so it plays like the other mixes and is the
        // same mix as the desktop's.
        val list = coroutineScope {
            out.values.take(10).map { rel -> async { rel.browseId?.let { music.albumSongs(it).getOrNull() }.orEmpty().take(3) } }.flatMap { it.await() }
        }.filter { isStreamable(it.id) }.map { it.toHomeSong() }.distinctBy { it.videoId }.take(24)
        if (list.size < 4) return null
        return CuratedMix(
            id = "release",
            kind = MixKind.RELEASE_RADAR,
            title = "Release radar",
            subtitle = "New releases from artists you play",
            items = list,
            generatedAt = System.currentTimeMillis(),
        )
    }

    /**
     * Playlists by genre and by vibe, built from the listener's own favourites.
     *
     * The top artists by [Taste] are looked up on MusicBrainz (cached for good after the first time),
     * grouped into broad genres and into vibes, and each group weighted by how much its artists are
     * actually played. The strongest few become mixes: the listener's favourite songs by those artists
     * blended with radio from each, so a mix is recognisably theirs and still has new things in it.
     */
    private suspend fun generateTasteMixes(): List<CuratedMix> {
        val artists = favouriteArtists().take(TASTE_ARTISTS)
        if (artists.size < 2) return emptyList()
        val tags = artists.associateWith { genres.tagsFor(it.name) }
        // Nothing came back at all: offline, or MusicBrainz is down. Try again later instead of
        // concluding the listener has no genres.
        if (tags.values.all { it == null }) return emptyList()

        val genreBuckets = Taste.buckets(artists) { a -> tags[a]?.let { Taste.genreShares(it.genres) }.orEmpty() }
        val vibeBuckets = Taste.buckets(artists) { a -> tags[a]?.let { Taste.vibeShares(it.genres, it.tags) }.orEmpty() }

        val now = System.currentTimeMillis()
        val used = mutableSetOf<Set<String>>()

        // The strongest buckets worth a mix. A bucket made of exactly the same artists as one already
        // chosen is skipped: one band tagged both "britpop" and "rock" would otherwise be two
        // identical playlists.
        fun <K> strongest(buckets: List<Taste.Bucket<K>>): List<Taste.Bucket<K>> {
            val top = buckets.firstOrNull()?.weight ?: return emptyList()
            return buckets
                .filter { it.weight >= top * MIN_BUCKET_SHARE }
                .filter { bucket -> used.add(bucket.artists.take(4).map { it.name }.toSet()) }
                .take(MAX_PER_KIND)
        }

        val genreMixes = strongest(genreBuckets).map { bucket ->
            suspend {
                mixFrom(
                    id = "genre_" + bucket.key.replace(' ', '_'),
                    kind = MixKind.GENRE,
                    title = Taste.displayName(bucket.key),
                    subtitle = "From ${names(bucket.artists)}, and more like them",
                    artists = bucket.artists,
                    generatedAt = now,
                )
            }
        }
        val vibeMixes = strongest(vibeBuckets).map { bucket ->
            suspend {
                mixFrom(
                    id = "vibe_" + bucket.key.name.lowercase(),
                    kind = MixKind.VIBE,
                    title = bucket.key.title,
                    subtitle = bucket.key.subtitle,
                    artists = bucket.artists,
                    generatedAt = now,
                )
            }
        }
        return coroutineScope {
            (genreMixes + vibeMixes).map { build -> async { build() } }.mapNotNull { it.await() }
        }
    }

    /** A mix from a group of artists: their best-loved songs, blended with radio from each. */
    private suspend fun mixFrom(
        id: String,
        kind: MixKind,
        title: String,
        subtitle: String,
        artists: List<Taste.ScoredArtist>,
        generatedAt: Long,
    ): CuratedMix? {
        val members = artists.take(4)
        val favourites = members.flatMap { it.songs.take(3) }
            .sortedByDescending { it.score }
            .map { it.toHomeSong() }
        val radios = coroutineScope {
            members.map { artist ->
                async {
                    music.radio(artist.songs.first().id).getOrDefault(emptyList()).drop(1)
                        .filter { isStreamable(it.id) }
                        .map { it.toHomeSong() } to artist.score
                }
            }.map { it.await() }
        }
        // Favourites carry a bit over a third of the weight until they run out, so the mix opens on
        // songs the listener knows and keeps finding new ones.
        val total = members.sumOf { it.score }
        val items = Taste.blend(listOf(favourites to total * 0.6) + radios, limit = 40) { it.videoId }
        if (items.size < 8) return null
        return CuratedMix(id, kind, title, subtitle, items, generatedAt)
    }

    /** The listener's artists by [Taste], keeping only songs that can seed a YouTube radio. */
    private suspend fun favouriteArtists(): List<Taste.ScoredArtist> =
        Taste.artists(Taste.songs(dao.playsWithSongs(), System.currentTimeMillis()))
            .map { a -> a.copy(songs = a.songs.filter { isStreamable(it.id) }) }
            .filter { it.songs.isNotEmpty() }

    /** "Oasis, Blur" or "Oasis", for a subtitle. */
    private fun names(artists: List<Taste.ScoredArtist>): String =
        artists.take(2).joinToString(", ") { it.name }

    // ── Helpers ──────────────────────────────────────────────────────────────

    // The day's mix turns over with the part of the day, or after three hours; ListenBrainz and Spotify
    // lists twice a day (weekly ones land on Mondays, a Daily Mix daily); "because" daily; the rest
    // weekly. The same on every device (HomeSync), so they agree on when a mix is due.
    private fun isStale(mix: CuratedMix): Boolean = HomeSync.isStale(mix, System.currentTimeMillis())

    /** The account's copy of [id], if it has one. */
    private fun sharedMix(id: String): CuratedMix? = _shared.value?.mixes?.firstOrNull { it.id == id }

    private fun currentDaypart(): Pair<List<Int>, String> =
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> (5..11).toList() to "Morning"
            in 12..16 -> (12..16).toList() to "Afternoon"
            in 17..21 -> (17..21).toList() to "Evening"
            else -> listOf(22, 23, 0, 1, 2, 3, 4) to "Late night"
        }

    private fun isStreamable(id: String): Boolean =
        id.isNotBlank() && !id.startsWith("content://") && !id.startsWith("file://")

    private fun SongStat.toHomeSong() = HomeItem(title = title, subtitle = artist, thumbnailUrl = thumbnailUrl, videoId = id)
    private fun Taste.ScoredSong.toHomeSong() = HomeItem(title = title, subtitle = artist, thumbnailUrl = thumbnailUrl, videoId = id)
    private fun MusicItem.toHomeSong() = HomeItem(title = title, subtitle = artist, thumbnailUrl = thumbnailUrl, videoId = id)

    private suspend fun persist(list: List<CuratedMix>, key: Preferences.Key<String> = mixesKey) {
        runCatching { context.mixesStore.edit { it[key] = json.encodeToString(list) } }
    }

    private suspend fun loadCached(key: Preferences.Key<String> = mixesKey): List<CuratedMix> = runCatching {
        context.mixesStore.data.first()[key]?.let { json.decodeFromString<List<CuratedMix>>(it) }
    }.getOrNull() ?: emptyList()

    private suspend fun lastAttemptAt(): Long = runCatching {
        context.mixesStore.data.first()[attemptKey]
    }.getOrNull() ?: 0L

    private suspend fun recordAttempt() {
        runCatching { context.mixesStore.edit { it[attemptKey] = System.currentTimeMillis() } }
    }

    private companion object {
        val RELEASE_SHELVES = listOf("single", "album", "release", "new")

        /** How long to wait before trying again to build a mix there was too little history for. */
        const val MISSING_RETRY_MS = 6 * 60 * 60 * 1000L

        /** Favourite artists looked up for genres and vibes. Two MusicBrainz requests each, once ever. */
        const val TASTE_ARTISTS = 12

        /** Genre and vibe mixes each, at most. */
        const val MAX_PER_KIND = 3

        /** A genre or vibe needs this share of the strongest one's weight to get a mix. */
        const val MIN_BUCKET_SHARE = 0.2
    }
}
