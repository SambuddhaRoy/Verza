package com.verza.data.youtube

import com.verza.data.Card
import com.verza.data.Section
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10

// Search results in order of how well each matches what was typed. YouTube's own order mixes in songs
// by anyone, fans' profiles and podcasts: "nights frank ocean" had Passionfruit second. The desktop's
// catalog.js ranks the same way, and RankTest and its test-search.cjs run the same cases.

/** A result and what it's judged by: who made it ([by]), its album, and how much it's played or followed. */
internal data class Hit(val card: Card, val by: String = "", val album: String = "", val size: Double? = null)

private val COUNT = Regex("""([\d.]+)\s*([KMB]?)\s+(?:plays|views|monthly|subscriber)""", RegexOption.IGNORE_CASE)

/** "498M plays" as a number; null when it says nothing. */
internal fun countIn(s: String): Double? = COUNT.find(s)?.let { m ->
    m.groupValues[1].toDoubleOrNull()?.times(when (m.groupValues[2].uppercase()) { "K" -> 1e3; "M" -> 1e6; "B" -> 1e9; else -> 1.0 })
}

private val YEAR = Regex("""\d{4}""")
private val RECORDS = setOf("Album", "Single", "EP")

/** The rows of a search for one kind of thing. */
internal fun parseHits(response: JsonElement, kind: Filter): List<Hit> =
    response.findAll("musicResponsiveListItemRenderer").mapNotNull { row ->
        val card = parseResultRow(row) ?: return@mapNotNull null
        val columns = row["flexColumns"] as? JsonArray ?: return@mapNotNull null
        val parts = columns.getOrNull(1).bylineParts()
        when (kind) {
            Filter.SONGS -> {
                val names = parts.filter { it != "Song" && !it.isDuration() && countIn(it) == null }
                card.takeIf { it.song != null }?.let { Hit(it, names.firstOrNull().orEmpty(), names.getOrNull(1).orEmpty(), countIn(columns.getOrNull(2).runTexts().joinToString(""))) }
            }
            else -> card.takeIf { it.page != null }?.let { hitOf(it, parts, kind) }
        }
    }.distinctBy { it.card.song?.id ?: it.card.page }

/** The artists, records and playlists among a mixed search's rows, each told by the word its line starts with. */
internal fun parseMixed(response: JsonElement): Map<Filter, List<Hit>> =
    response.findAll("musicResponsiveListItemRenderer").mapNotNull { row ->
        val parts = (row["flexColumns"] as? JsonArray)?.getOrNull(1).bylineParts()
        val kind = when (parts.firstOrNull()) { "Artist" -> Filter.ARTISTS; in RECORDS -> Filter.ALBUMS; "Playlist" -> Filter.PLAYLISTS; else -> return@mapNotNull null }
        val card = parseResultRow(row)?.takeIf { it.page != null } ?: return@mapNotNull null
        kind to hitOf(card, parts, kind)
    }.distinctBy { it.second.card.page }.groupBy({ it.first }, { it.second })

private fun hitOf(card: Card, parts: List<String>, kind: Filter) = Hit(
    card,
    by = if (kind == Filter.ALBUMS) parts.firstOrNull { it !in RECORDS && !YEAR.matches(it) }.orEmpty() else "",
    size = if (kind == Filter.ALBUMS) null else countIn(parts.joinToString(" ")),
)

/** YouTube's own "top result": an artist, a song (or its video) or a record. Null for anything else it may offer. */
internal fun parseTop(response: JsonElement): Hit? {
    val shelf = response.findFirst("musicCardShelfRenderer") as? JsonObject ?: return null
    val run = shelf["title"]?.findFirst("runs")?.array?.firstOrNull() ?: return null
    val title = run.child("text").string ?: return null
    val parts = shelf["subtitle"].bylineParts()
    val kind = parts.firstOrNull() ?: return null
    val art = shelf["thumbnail"].thumbnail()
    val video = run.findFirst("watchEndpoint").child("videoId").string
    val page = run.findFirst("browseEndpoint").child("browseId").string
    val subtitle = parts.joinToString(" • ")
    return when {
        video != null && kind in setOf("Song", "Video") -> {
            val by = parts.drop(1).firstOrNull { !it.isDuration() && countIn(it) == null }.orEmpty()
            Hit(Card(title, subtitle, art, song = com.verza.data.Song(video, title, by.ifEmpty { "Unknown artist" }, art = art, durationMs = parts.lastOrNull { it.isDuration() }.durationMs())), by, size = countIn(subtitle))
        }
        page != null && kind == "Artist" -> hitOf(Card(title, subtitle, art, page = page), parts, Filter.ARTISTS)
        page != null && kind in RECORDS -> hitOf(Card(title, subtitle, art, page = page), parts, Filter.ALBUMS)
        else -> null
    }
}

private val FILLER = setOf("a", "an", "the", "of", "and", "by", "in", "on", "to", "feat", "ft", "song", "songs", "official", "video", "audio", "lyrics", "music")

/** Someone else's take on a song or record, which isn't what's meant unless it's asked for. */
internal val TAKES = Regex("""\b(karaoke|tribute|lullaby|lullabies|slowed|sped up|nightcore|8d|type beat|workout (?:mix|version)|in the style of|made famous|cover version|instrumental|versions? of|ringtone)\b""", RegexOption.IGNORE_CASE)
/** A record of remixes comes after the records. A song's remix can be the one everybody knows. */
private val REMIX = Regex("""\bremix(es)?\b""", RegexOption.IGNORE_CASE)
private val MARKS = Regex("""\p{M}+""")
private val APART = Regex("""[^\p{L}\p{N}]+""")
private val SHOUT = Regex("""(\p{L})!(?=\p{L})""")
private val QUOTES = Regex("['’`]")
private val SPACE = Regex("""\s+""")

internal fun plain(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
    .replace('$', 's').replace(SHOUT, "$1i").replace(QUOTES, "")

/** Its words; a word with punctuation inside is also itself without it ("ac/dc": ac, dc, acdc). */
private fun words(s: String): Set<String> = plain(s).split(SPACE).flatMapTo(LinkedHashSet()) { w ->
    val bits = w.split(APART).filter { it.isNotEmpty() }
    if (bits.size > 1) bits + bits.joinToString("") else bits
}

internal fun asked(query: String): List<String> {
    val all = plain(query).split(SPACE).map { it.replace(APART, "") }.filter { it.isNotEmpty() }
    return all.filterNot { it in FILLER }.ifEmpty { all }
}

/** One slip in a word of four letters or more, two from eight. */
private fun near(a: String, b: String): Boolean {
    val short = minOf(a.length, b.length)
    val max = if (short >= 8) 2 else if (short >= 4) 1 else 0
    if (abs(a.length - b.length) > max) return false
    if (max == 0) return a == b
    var row = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val next = IntArray(b.length + 1)
        next[0] = i
        for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        row = next
    }
    return row[b.length] <= max
}

/** How much of the query is in [s], 0 to 1. Its last word may be half typed. */
internal fun covers(q: List<String>, s: String): Double {
    if (q.isEmpty()) return 0.0
    val has = words(s)
    return q.indices.count { i -> has.any { h -> h == q[i] || near(q[i], h) || (i == q.lastIndex && q[i].length > 1 && h.startsWith(q[i])) } }.toDouble() / q.size
}

private fun same(a: String, b: String) = asked(a) == asked(b)
private fun latin(s: String) = s.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }

/**
 * [list] with what matches the query first and what doesn't gone. When nothing matches all of it (a
 * line of lyrics, a mood) YouTube's order stands, since it knows more than the words do. [artist] is
 * the query when it names one, whose own songs and records then come first.
 */
internal fun rank(query: String, list: List<Hit>, kind: Filter, artist: String = ""): List<Hit> {
    class Scored(val hit: Hit, val at: Int, val match: Double, val keys: List<Int>)
    val q = asked(query)
    val most = list.maxOfOrNull { it.size ?: 0.0 } ?: 0.0
    val scored = list.mapIndexed { i, h ->
        val title = h.card.title
        var match = covers(q, if (kind == Filter.ARTISTS) title else "$title ${h.by.ifEmpty { h.card.subtitle }} ${h.album}")
        // An artist named in a longer query is wholly what was asked for: Coldplay, in "yellow coldplay".
        if (kind == Filter.ARTISTS && match < 1 && asked(title).all { w -> q.any { near(it, w) } }) match = 1.0
        // Another script (a Hindi title for a query in Latin letters) can't be told by its letters.
        if (match < 0.5 && latin(query) != latin(title)) match = 0.5
        val tier = if (match == 1.0) 0 else if (match >= 0.5) 1 else 2
        val keys = if (kind == Filter.PLAYLISTS) {
            // Playlists anyone can make, so what people play counts for more than the name.
            listOf(tier, -floor(log10((h.size ?: 0.0) + 1) / 2).toInt(), i)
        } else listOf(
            tier,
            if (artist.isNotEmpty() && kind != Filter.ARTISTS && covers(asked(artist), h.by) < 1) 1 else 0,
            if ((TAKES.containsMatchIn(title) && !TAKES.containsMatchIn(query)) || (kind == Filter.ALBUMS && REMIX.containsMatchIn(title) && !REMIX.containsMatchIn(query))) 1 else 0,
            if (same(title, query) || (kind != Filter.ARTISTS && same("$title ${h.by}", query))) 0 else 1,
            if (h.size != null && most > 0) floor(log10(most / maxOf(h.size, 1.0)) / 1.5).toInt() else 0,
            i,
        )
        Scored(h, i, match, keys)
    }
    val full = scored.count { it.match == 1.0 }
    val some = scored.any { it.match >= 0.5 }
    val kept = scored.filter {
        when {
            full == 0 -> kind != Filter.ARTISTS || !some || it.match >= 0.5
            // A long query may be a line of the song: YouTube's first answer to it stays.
            it.at == 0 && q.size >= 4 -> true
            else -> it.match == 1.0 || (it.match >= 0.5 && full < 5)
        }
    }
    val known = if (kind == Filter.ARTISTS) kept.filter { (it.hit.size ?: 0.0) >= 1000 } else emptyList()
    return known.ifEmpty { kept }
        .sortedWith { a, b -> a.keys.indices.firstOrNull { a.keys[it] != b.keys[it] }?.let { a.keys[it].compareTo(b.keys[it]) } ?: 0 }
        .map { it.hit }
        // A song is often listed twice, from its single and from its album: the first of them is enough.
        .let { l -> if (kind == Filter.SONGS) l.distinctBy { plain(it.card.title) + "\u0000" + plain(it.by) } else l }
}

/** What was found, each kind in order. A query that's an artist's name puts what they made first. */
internal fun ordered(query: String, found: Map<Filter, List<Hit>>): Map<Filter, List<Hit>> {
    // Told by who made most of it: a band called Yellow doesn't make "yellow" a search for them.
    val names = (found[Filter.SONGS].orEmpty() + found[Filter.ALBUMS].orEmpty()).map { it.by }
    val q = asked(query)
    val by = if (names.isNotEmpty() && names.count { covers(q, it) == 1.0 } * 3 >= names.size) query else ""
    return found.mapValues { (kind, list) -> rank(query, list, kind, by) }
}

/** Everything found as the sections of the page, with the one most likely meant on top. */
internal fun arrange(query: String, found: Map<Filter, List<Hit>>, first: Hit?): List<Section> {
    val out = ordered(query, found).toMutableMap()
    val q = asked(query)
    val songs = out[Filter.SONGS].orEmpty()
    var top = first
    // A video of a song that's here as itself gives way to it.
    if (top?.card?.song != null && top.card.subtitle.startsWith("Video")) {
        val video = top
        songs.firstOrNull { covers(asked(video.card.title), it.card.title) == 1.0 && covers(asked(it.by), video.by + " " + video.card.title) == 1.0 }?.let { top = it }
    }
    if (top == null) top = out[Filter.ARTISTS].orEmpty().firstOrNull { same(it.card.title, query) && (it.size ?: 0.0) >= 10_000 }
        ?: songs.firstOrNull()?.takeIf { covers(q, it.card.title + " " + it.by) == 1.0 }
    fun sameSong(a: Hit, b: Hit) = a.card.song?.id == b.card.song?.id || (same(a.card.title, b.card.title) && same(a.by, b.by))
    top?.let { t ->
        if (t.card.song != null) {
            // The search's own row has the album and length the card leaves out.
            if (!t.card.subtitle.startsWith("Video")) found[Filter.SONGS].orEmpty().firstOrNull { sameSong(it, t) }?.let { top = it }
            out[Filter.SONGS] = songs.filterNot { sameSong(it, t) }
        } else for (kind in listOf(Filter.ARTISTS, Filter.ALBUMS)) out[kind] = out[kind].orEmpty().filterNot { it.card.page == t.card.page }
    }
    val singer = top?.takeIf { it.card.song != null }?.by.orEmpty().split(", ", " & ").map(::plain)
    // Beside everything else, only artists who were asked for, or whose song came first, are worth a place.
    out[Filter.ARTISTS] = out[Filter.ARTISTS].orEmpty().filter {
        (covers(q, it.card.title) > 0 && ((it.size ?: 0.0) >= 1000 || same(it.card.title, query))) || plain(it.card.title) in singer
    }
    return listOf(
        Section("Top result", listOfNotNull(top?.card)),
        Section("Songs", out[Filter.SONGS].orEmpty().take(6).map { it.card }),
        Section("Artists", out[Filter.ARTISTS].orEmpty().take(3).map { it.card }),
        Section("Albums", out[Filter.ALBUMS].orEmpty().take(6).map { it.card }),
        Section("Playlists", out[Filter.PLAYLISTS].orEmpty().take(4).map { it.card }),
    ).filter { it.cards.isNotEmpty() }
}
