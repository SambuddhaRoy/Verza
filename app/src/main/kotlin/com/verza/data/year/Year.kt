package com.verza.data.year

import com.verza.data.mixes.PlayWithSong
import com.verza.data.mixes.Taste
import com.verza.data.shownTitle
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Your year in music, counted as the desktop's src/main/year.js counts it (YearTest has its cases;
 * keep the two the same). The phone keeps every listen with the time really heard (play_events), so a
 * year is those listens added up: minutes, top songs and artists, the days and the hours. From outside
 * (YearRepository) come each top artist's genres and the year each top song first came out
 * (MusicBrainz), and how many people listen to each top artist in a month (YouTube Music).
 */
object Year {
    /** A listen counts as a play from half a minute, as streaming services count them. */
    const val PLAY_MS = 30_000L

    /** The year to show: this one in December, the one before after that. */
    fun shown(now: LocalDate = LocalDate.now()) = if (now.monthValue == 12) now.year else now.year - 1

    /** December and January: when Home has its card and the first start asks to see it. */
    fun inSeason(now: LocalDate = LocalDate.now()) = now.monthValue == 12 || now.monthValue == 1

    data class SongTotal(val id: String, val title: String, val artist: String, val art: String?, val plays: Int, val minutes: Int)
    data class ArtistTotal(val name: String, val minutes: Int, val plays: Int, val songs: Int, val art: String?)
    data class Day(val day: LocalDate, val minutes: Int)

    data class Summary(
        val year: Int,
        val minutes: Int,
        val plays: Int,
        val songsCount: Int,
        val artistsCount: Int,
        val activeDays: Int,
        val streak: Int,
        val bigDay: Day?,
        val first: SongTotal?,
        val topSongs: List<SongTotal>,
        val topArtists: List<ArtistTotal>,
        /** Minutes in each hour of the day. */
        val hours: List<Int>,
        /** "morning", "afternoon", "evening" or "late", and its share of the year's listening. */
        val daypart: String,
        val daypartShare: Double,
        val enough: Boolean,
        /** The year's playlists besides its top songs. */
        val lists: Lists = Lists(emptyList(), emptyList(), emptyList()),
    )

    /**
     * Each month's three most played (each song once, in the first month it led), what played most in
     * the year's part of the day, and the five top artists' most played, a song from each in turn.
     */
    data class Lists(val months: List<SongTotal>, val part: List<SongTotal>, val artists: List<SongTotal>)

    data class Genres(val genre: String, val subGenre: String, val top: List<Pair<String, Double>>)
    data class Era(val year: Int, val age: Int, val decades: List<Pair<Int, Double>>, val oldest: Int)
    data class Mainstream(val score: Int, val niche: Pair<String, Long>?)

    /** A year with what came from outside; [complete] once every lookup is back. */
    data class Story(
        val sum: Summary,
        val genres: Genres?,
        val era: Era?,
        val mainstream: Mainstream?,
        val type: String,
        val complete: Boolean,
        /** The top artists' pictures, by name lowercased, where known. */
        val pictures: Map<String, String> = emptyMap(),
    )

    /** Letters and digits only, accents off: for telling whether two names are the same. */
    fun norm(s: String?): String =
        Normalizer.normalize(s.orEmpty(), Normalizer.Form.NFKD).replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "")

    /** A title as MusicBrainz names the recording: no "(Remastered 2011)", no " - Live at ...". */
    fun baseTitle(t: String): String = t.replace(Regex("""\s*[(\[][^)\]]*[)\]]"""), "").replace(Regex("""\s+-\s+.*$"""), "").trim().ifEmpty { t }

    private fun daypartOf(h: Int) = when (h) { in 5..11 -> "morning"; in 12..16 -> "afternoon"; in 17..21 -> "evening"; else -> "late" }
    private val PARTS = listOf("morning", "afternoon", "evening", "late")
    private fun minutes(ms: Long) = (ms / 60_000.0).roundToInt()

    /** Year [year] from every listen there is. */
    fun summarize(plays: List<PlayWithSong>, year: Int, zone: ZoneId = ZoneId.systemDefault()): Summary {
        class SongAcc(val id: String, val title: String, val artist: String, var art: String?) {
            var plays = 0; var ms = 0L
            val month = LongArray(12); val part = LongArray(4)
        }
        class ArtistAcc(val name: String) { var plays = 0; var ms = 0L; val songs = HashSet<String>() }
        val songs = LinkedHashMap<String, SongAcc>()
        val artists = LinkedHashMap<String, ArtistAcc>()
        val days = sortedMapOf<LocalDate, Long>()
        val hours = LongArray(24)
        var total = 0L
        var count = 0
        var first: PlayWithSong? = null
        val ofYear = plays.filter { it.listenedMs > 0 && Instant.ofEpochMilli(it.playedAt).atZone(zone).year == year }
        val whole = Taste.wholeNames(ofYear.map { it.artist to it.title })
        for (p in ofYear) {
            val at = Instant.ofEpochMilli(p.playedAt).atZone(zone)
            total += p.listenedMs
            hours[at.hour] += p.listenedMs
            days.merge(at.toLocalDate(), p.listenedMs, Long::plus)
            val play = if (p.listenedMs >= PLAY_MS) 1 else 0
            count += play
            if (first == null || p.playedAt < first.playedAt) first = p
            // The same song from two places (its video and its album track) is one song.
            val artist = Taste.cleanArtist(p.artist, whole)
            val title = shownTitle(p.title, p.artist)
            val key = norm(title) + "\u0000" + norm(artist)
            val s = songs.getOrPut(key) { SongAcc(p.songId, title, p.artist, p.thumbnailUrl) }
            s.plays += play; s.ms += p.listenedMs
            s.month[at.monthValue - 1] += p.listenedMs; s.part[PARTS.indexOf(daypartOf(at.hour))] += p.listenedMs
            if (s.art == null) s.art = p.thumbnailUrl
            if (artist.isNotEmpty()) {
                val a = artists.getOrPut(artist.lowercase()) { ArtistAcc(artist) }
                a.plays += play; a.ms += p.listenedMs; a.songs += key
            }
        }
        val ranking = compareByDescending<SongAcc> { it.plays }.thenByDescending { it.ms }
        fun asTotal(it: SongAcc) = SongTotal(it.id, it.title, it.artist, it.art, it.plays, minutes(it.ms))
        val topSongs = songs.values.sortedWith(ranking).take(50).map(::asTotal)
        val ranked = artists.values.sortedWith(compareByDescending<ArtistAcc> { it.ms }.thenByDescending { it.plays })
        val topArtists = ranked.take(10).map { a ->
            // Their picture until a better one is found: the cover of their most-played song.
            val best = topSongs.firstOrNull { Taste.cleanArtist(it.artist, whole).equals(a.name, ignoreCase = true) }
            ArtistTotal(a.name, minutes(a.ms), a.plays, a.songs.size, best?.art)
        }
        // The longest run of days with music, inside the year.
        var streak = if (days.isEmpty()) 0 else 1
        var run = 1
        days.keys.zipWithNext { a, b -> run = if (ChronoUnit.DAYS.between(a, b) == 1L) run + 1 else 1; if (run > streak) streak = run }
        var big: Pair<LocalDate, Long>? = null
        for ((d, ms) in days) if (big == null || ms > big.second) big = d to ms
        val parts = linkedMapOf("morning" to 0L, "afternoon" to 0L, "evening" to 0L, "late" to 0L)
        hours.forEachIndexed { h, ms -> parts[daypartOf(h)] = parts.getValue(daypartOf(h)) + ms }
        var part = "evening"
        for ((k, v) in parts) if (v > parts.getValue(part)) part = k
        // The year's playlists: the desktop's lists, the same way.
        val all = songs.values.toList()
        val byMonth = LinkedHashSet<SongAcc>()
        for (m in 0 until 12) all.filter { it.month[m] > 0 }.sortedWith(compareByDescending<SongAcc> { it.month[m] }.then(ranking)).take(3).forEach { byMonth += it }
        val pi = PARTS.indexOf(part)
        val inPart = all.filter { it.part[pi] > 0 }.sortedWith(compareByDescending<SongAcc> { it.part[pi] }.then(ranking)).take(30)
        val theirs = ranked.take(5).map { a -> a.songs.mapNotNull { songs[it] }.sortedWith(ranking).take(5) }
        val byArtist = (0 until 5).flatMap { r -> theirs.mapNotNull { it.getOrNull(r) } }
        return Summary(
            year = year,
            minutes = minutes(total),
            plays = count,
            songsCount = songs.size,
            artistsCount = artists.size,
            activeDays = days.size,
            streak = streak,
            bigDay = big?.let { Day(it.first, minutes(it.second)) },
            first = first?.let { SongTotal(it.songId, shownTitle(it.title, it.artist), it.artist, it.thumbnailUrl, 1, minutes(it.listenedMs)) },
            topSongs = topSongs,
            topArtists = topArtists,
            hours = hours.map(::minutes),
            daypart = part,
            daypartShare = if (total > 0) parts.getValue(part).toDouble() / total else 0.0,
            enough = total >= 3_600_000L && count >= 15 && artists.size >= 3,
            lists = Lists(byMonth.map(::asTotal), inPart.map(::asTotal), byArtist.map(::asTotal)),
        )
    }

    /**
     * How old the music is: the year it mostly came out (the median, by minutes), and the listener's
     * age if that was when they were sixteen, the age whose songs people love for life. Only when most
     * of the year's listening could be dated.
     */
    fun eraOf(dated: List<SongTotal>, released: List<Int>, now: Int): Era? {
        val withYear = dated.mapIndexed { i, t -> released.getOrElse(i) { 0 } to maxOf(1, t.minutes) }.filter { it.first > 0 }
        val all = dated.sumOf { maxOf(1, it.minutes) }
        val have = withYear.sumOf { it.second }
        if (withYear.size < 4 || have < all * 0.4) return null
        val sorted = withYear.sortedBy { it.first }
        var acc = 0
        var median = sorted.first().first
        for ((y, m) in sorted) { acc += m; if (acc >= have / 2.0) { median = y; break } }
        val decades = sorted.groupBy { it.first / 10 * 10 }.mapValues { (_, xs) -> xs.sumOf { it.second } }
            .entries.sortedByDescending { it.value }.take(4).map { it.key to it.value.toDouble() / have }
        return Era(median, (now - median + 16).coerceIn(12, 90), decades, sorted.first().first)
    }

    /** "Artist • 5.56M monthly audience" as 5,560,000; 0 when it gives no number. */
    fun audienceIn(subtitle: String?): Long {
        val m = Regex("""([\d.,]+)\s*([KMB])?\s+(?:monthly audience|monthly listeners|subscribers)""", RegexOption.IGNORE_CASE).find(subtitle.orEmpty()) ?: return 0
        val n = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return 0
        return (n * when (m.groupValues[2].uppercase()) { "K" -> 1e3; "M" -> 1e6; "B" -> 1e9; else -> 1.0 }).roundToInt().toLong()
    }

    /**
     * How well known the year's artists are, 0 to 100, from how many listen to each in a month (a hundred
     * thousand is 0, three hundred million is 100, on a log scale), weighted by time spent with them.
     * And the least known of them, when they're far from famous.
     */
    fun mainstreamOf(artists: List<ArtistTotal>, audience: List<Long?>): Mainstream? {
        val known = artists.mapIndexedNotNull { i, a -> audience.getOrNull(i)?.takeIf { it > 0 }?.let { a to it } }
        if (known.size < 3) return null
        fun pop(n: Long) = ((log10(n.toDouble()) - 5) / (log10(3e8) - 5)).coerceIn(0.0, 1.0)
        val w = known.sumOf { maxOf(1, it.first.minutes) }
        val score = (100 * known.sumOf { pop(it.second) * maxOf(1, it.first.minutes) } / w).roundToInt()
        val least = known.minBy { it.second }
        return Mainstream(score, if (least.second < 5_000_000) least.first.name to least.second else null)
    }

    /** What kind of listener the year shows: the strongest of a few signs, each measured against where it starts to count. */
    fun typeOf(sum: Summary, era: Era?, mainstream: Mainstream?, now: Int): String {
        val top = sum.topArtists.firstOrNull()
        val song = sum.topSongs.firstOrNull()
        val signs = listOf(
            "devotee" to (top?.let { it.minutes.toDouble() / maxOf(1, sum.minutes) / 0.25 } ?: 0.0),
            "replayer" to (song?.let { it.plays / 40.0 } ?: 0.0),
            "explorer" to sum.artistsCount.toDouble() / maxOf(1, sum.plays) / 0.3,
            "nightowl" to (if (sum.daypart == "late") sum.daypartShare / 0.4 else 0.0),
            "timetraveller" to (era?.let { (now - it.year) / 20.0 } ?: 0.0),
            "tastemaker" to (mainstream?.let { (100 - it.score) / 60.0 } ?: 0.0),
        )
        var best = signs.first()
        for (s in signs) if (s.second > best.second) best = s
        return if (best.second >= 1) best.first else "allrounder"
    }

    /**
     * The year's genres: each top artist's, weighted by the time spent with them, rolled up to broad
     * ones; the headline is the heaviest broad genre, and the sub-genre the heaviest kind of it. The
     * desktop's taste.classify.
     */
    fun genresOf(artists: List<ArtistTotal>, genres: List<List<Taste.Tag>>): Genres? {
        val weights = LinkedHashMap<String, Double>()
        artists.forEachIndexed { i, a ->
            val gs = genres.getOrNull(i).orEmpty()
            val strongest = gs.firstOrNull()?.count?.takeIf { it > 0 } ?: return@forEachIndexed
            for (g in gs) weights.merge(g.name, a.minutes * (maxOf(1, g.count).toDouble() / strongest), Double::plus)
        }
        if (weights.isEmpty()) return null
        val rolled = LinkedHashMap<String, Double>()
        for ((tag, w) in weights) rolled.merge(Taste.parentOf(tag), w, Double::plus)
        val genre = rolled.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenByDescending { if (it.key in Taste.TOP_LEVEL) 1 else 0 }).first().key
        val sub = weights.entries.filter { it.key != genre && Taste.parentOf(it.key) == genre }.maxByOrNull { it.value }?.key.orEmpty()
        val total = rolled.values.sum().takeIf { it > 0 } ?: 1.0
        return Genres(genre, sub, rolled.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value / total })
    }
}
