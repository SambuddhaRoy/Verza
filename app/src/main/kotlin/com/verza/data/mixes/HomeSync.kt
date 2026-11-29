package com.verza.data.mixes

import com.verza.data.youtube.YouTube
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Calendar

/**
 * The same Home on every device signed in to one YouTube Music account, in the desktop's format
 * (homesync.js). Verza has no server, so the account holds it: a private playlist called "Verza Home",
 * its songs Home's mixes one after another, its description saying which mix is which (id, kind, name,
 * when it was made, how many songs). Each device takes any mix newer than its own and shares the ones
 * it makes, so a mix made on one shows on all.
 *
 * A share is a new playlist, filled, and only then the old one deleted: a device reading meanwhile
 * finds the old one whole, or the new one with every song in it. One with fewer songs than its
 * description adds up to is half written, and passed over.
 */
class HomeSync(private val youtube: YouTube) {
    /** A Home on the account: its playlist, when it was shared, its mixes. */
    @Serializable
    data class Home(val id: String, val at: Long, val mixes: List<CuratedMix>)

    /** Every Verza Home the last read found, to delete once a new one is shared. */
    private var seen: List<String> = emptyList()

    /** The account's Home, the newest whole one; null when there's none yet. Throws when it can't be read. */
    suspend fun read(): Home? {
        val ids = youtube.playlistsCalled(TITLE)
        var best: Home? = null
        for (id in ids) {
            val (description, songs) = runCatching { youtube.playlistWhole(id) { MARK in it } }.getOrNull() ?: continue
            val home = parse(id, description, songs.map { HomeItem(it.title, it.artist, it.art, videoId = it.id) }) ?: continue
            if (best == null || home.at > best.at) best = home
        }
        seen = ids
        return best
    }

    /** Shares [mixes] as Home: a new playlist, filled, then the ones read before deleted. Null if refused. */
    suspend fun share(mixes: List<CuratedMix>, now: Long = System.currentTimeMillis()): Home? {
        val ready = mixes.map { m -> m.copy(items = m.items.filter { it.videoId?.matches(VIDEO_ID) == true }) }.filter { it.items.isNotEmpty() }
        val (description, count) = head(ready, now)
        val kept = ready.take(count)
        val id = youtube.createPlaylist(TITLE, description) ?: return null
        if (!youtube.addAll(id, kept.flatMap { m -> m.items.map { it.videoId!! } })) {
            runCatching { youtube.deletePlaylist(id) }
            return null
        }
        // Not those found now: one another device has only just made would go too.
        for (old in seen) if (old != id) runCatching { youtube.deletePlaylist(old) }
        seen = listOf(id)
        return Home(id, now, kept)
    }

    companion object {
        const val TITLE = "Verza Home"
        private const val MARK = "verza-home "
        private const val LEAD = "Verza keeps your Home here, so every device you sign in on shows the same one. "
        /** YouTube keeps a description of 3000 characters whole; 3500 didn't come back. */
        private const val MAX_HEAD = 3000
        private const val HOUR = 60 * 60 * 1000L
        private const val DAY = 24 * HOUR
        private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
        private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

        // Home's order: what the listener chose first, then the day's mix, and so on.
        private val ORDER = listOf(MixKind.SPOTIFY, MixKind.DAYLIST, MixKind.DISCOVER, MixKind.RELEASE_RADAR, MixKind.BECAUSE, MixKind.GENRE, MixKind.VIBE, MixKind.LISTENBRAINZ)

        @Serializable
        private data class Head(val v: Int, val at: Long, val s: List<Entry>)

        @Serializable
        private data class Entry(val id: String, val k: String, val t: String = "", val s: String = "", val at: Long = 0, val n: Int = 0, val a: String? = null)

        /** The kind as the desktop names it. */
        fun kindName(k: MixKind): String = when (k) {
            MixKind.DAYLIST -> "daylist"
            MixKind.DISCOVER -> "discover"
            MixKind.RELEASE_RADAR -> "release"
            MixKind.GENRE -> "genre"
            MixKind.VIBE -> "vibe"
            MixKind.LISTENBRAINZ -> "listenbrainz"
            MixKind.SPOTIFY -> "spotify"
            MixKind.BECAUSE -> "because"
        }

        private fun kindOf(name: String): MixKind? = MixKind.entries.firstOrNull { kindName(it) == name }

        /** The desktop's "lb-exploration" is "lb_exploration" here: one mix, one id. */
        fun canon(id: String): String = id.replace('-', '_')

        /** The day's part, the same hours on both: 5 to 11, 12 to 16, 17 to 21, and the night. */
        fun daypart(hour: Int): String = when (hour) { in 5..11 -> "morning"; in 12..16 -> "afternoon"; in 17..21 -> "evening"; else -> "late" }

        private fun hourOf(at: Long) = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.HOUR_OF_DAY)

        /** Old enough that the device that makes this kind should make it again. */
        fun isStale(mix: CuratedMix, now: Long): Boolean {
            val age = now - mix.generatedAt
            return when (mix.kind) {
                MixKind.DAYLIST -> age > 3 * HOUR || daypart(hourOf(mix.generatedAt)) != daypart(hourOf(now))
                MixKind.LISTENBRAINZ, MixKind.SPOTIFY -> age > 12 * HOUR
                MixKind.BECAUSE -> age > DAY
                else -> age > 7 * DAY
            }
        }

        /** Too old to show at all: nobody has made it again, so whatever made it has stopped. */
        fun isExpired(mix: CuratedMix, now: Long): Boolean {
            val age = now - mix.generatedAt
            return when (mix.kind) {
                MixKind.DAYLIST -> age > 12 * HOUR
                MixKind.LISTENBRAINZ, MixKind.SPOTIFY -> age > 2 * DAY
                else -> age > 14 * DAY
            }
        }

        /**
         * Home from this device's mixes and the account's: each mix the newest made, by whichever device.
         * Nothing is removed for being missing on one side (a device that can't make a mix, one without
         * ListenBrainz, would otherwise take it off every other); a mix goes when it expires.
         */
        fun merge(local: List<CuratedMix>, shared: Home?, now: Long): List<CuratedMix> {
            val by = LinkedHashMap<String, CuratedMix>()
            shared?.mixes?.forEach { by[it.id] = it }
            for (l in local) {
                val id = canon(l.id)
                val s = by[id]
                if (s == null || l.generatedAt > s.generatedAt) by[id] = l.copy(id = id)
            }
            return by.values.filter { it.items.isNotEmpty() && !isExpired(it, now) }
                .sortedBy { ORDER.indexOf(it.kind).let { i -> if (i < 0) ORDER.size else i } }
        }

        /** Whether this device has a mix the account doesn't, or a newer one: then it shares. */
        fun hasNews(merged: List<CuratedMix>, shared: Home?): Boolean {
            val by = shared?.mixes?.associateBy { it.id }.orEmpty()
            return merged.any { m -> by[m.id].let { it == null || m.generatedAt > it.generatedAt } }
        }

        /** The description: a line for a person, then what the songs are; as many mixes as fit, and how many. */
        fun head(mixes: List<CuratedMix>, at: Long): Pair<String, Int> {
            val entries = mixes.map { Entry(it.id, kindName(it.kind), it.title, it.subtitle, it.generatedAt, it.items.size, it.artist) }.toMutableList()
            while (true) {
                val text = LEAD + MARK + json.encodeToString(Head(1, at, entries))
                if (text.length <= MAX_HEAD || entries.isEmpty()) return text to entries.size
                entries.removeAt(entries.lastIndex)
            }
        }

        /** The mixes a description and its songs make, or null if it isn't one of ours or isn't all there. */
        fun parse(id: String, description: String, songs: List<HomeItem>): Home? {
            val start = description.indexOf(MARK).takeIf { it >= 0 } ?: return null
            val head = runCatching { json.decodeFromString<Head>(description.substring(start + MARK.length)) }.getOrNull() ?: return null
            if (head.v != 1 || head.s.sumOf { it.n } != songs.size) return null   // half written
            var i = 0
            val mixes = head.s.mapNotNull { e ->
                val part = songs.subList(i, i + e.n).filter { !it.videoId.isNullOrBlank() }
                i += e.n
                kindOf(e.k)?.takeIf { part.isNotEmpty() }?.let { CuratedMix(canon(e.id), it, e.t, e.s, part, e.at, e.a) }
            }
            return Home(id, head.at, mixes)
        }
    }
}
