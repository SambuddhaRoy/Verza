package com.verza.data.mixes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** The shared Home's rules (HomeSync), the desktop's cases (scripts/test-homesync.cjs); keep the two in step. */
class HomeSyncTest {
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val now = Calendar.getInstance().apply { set(2026, 10, 29, 18, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    private fun song(id: String) = HomeItem(id, "A", videoId = id.padEnd(11, 'x'))
    private fun mix(id: String, kind: MixKind, at: Long, vararg ids: String, artist: String? = null) =
        CuratedMix(id, kind, id, "", ids.map(::song), at, artist)

    @Test fun oneMixHasOneIdOnBoth() {
        assertEquals("lb_exploration", HomeSync.canon("lb-exploration"))
        assertEquals("because2", HomeSync.canon("because2"))
    }

    @Test fun dayPartsAreTheSameHoursOnBoth() {
        assertEquals(listOf("late", "morning", "morning", "afternoon", "afternoon", "evening", "evening", "late"),
            listOf(4, 5, 11, 12, 16, 17, 21, 22).map(HomeSync::daypart))
    }

    @Test fun aMixIsDueWhenItsDayPartOrTimeIsUp() {
        assertTrue(HomeSync.isStale(mix("daylist", MixKind.DAYLIST, now - 3 * hour / 2, "a"), now))    // this afternoon's
        assertFalse(HomeSync.isStale(mix("daylist", MixKind.DAYLIST, now - hour / 2, "a"), now))
        assertTrue(HomeSync.isStale(mix("because", MixKind.BECAUSE, now - 25 * hour, "a"), now))
        assertFalse(HomeSync.isStale(mix("genre_rock", MixKind.GENRE, now - 6 * day, "a"), now))
    }

    @Test fun eachMixIsTheNewestFromEitherSideAndNothingIsDroppedForBeingMissing() {
        val shared = HomeSync.Home("p", now - hour, listOf(mix("daylist", MixKind.DAYLIST, now - hour, "p1"), mix("genre_rock", MixKind.GENRE, now - 2 * day, "p2")))
        val local = listOf(mix("daylist", MixKind.DAYLIST, now - 2 * hour, "d1"), mix("discover", MixKind.DISCOVER, now - 3 * day, "d2"))
        val merged = HomeSync.merge(local, shared, now)
        assertEquals(listOf("daylist", "discover", "genre_rock"), merged.map { it.id })   // in Home's order
        assertEquals("p1", merged[0].items[0].title)                                     // the account's newer one
        assertTrue(HomeSync.hasNews(merged, shared))                                     // discover isn't there
        assertFalse(HomeSync.hasNews(HomeSync.merge(listOf(mix("daylist", MixKind.DAYLIST, now - 2 * hour, "d1")), shared, now), shared))
    }

    @Test fun anExpiredMixGoes() {
        val old = listOf(mix("daylist", MixKind.DAYLIST, now - 13 * hour, "x"), mix("genre_pop", MixKind.GENRE, now - 15 * day, "y"))
        assertEquals(emptyList<CuratedMix>(), HomeSync.merge(old, null, now))
    }

    @Test fun theDescriptionAndSongsComeBackAsTheSameMixesAndAHalfWrittenOneDoesNot() {
        val mixes = listOf(mix("daylist", MixKind.DAYLIST, now, "a", "b"), mix("because", MixKind.BECAUSE, now, "c", artist = "Coldplay"))
        val (text, count) = HomeSync.head(mixes, now)
        assertEquals(2, count)
        val back = HomeSync.parse("p", text, mixes.flatMap { it.items })!!
        assertEquals(listOf("daylist" to 2, "because" to 1), back.mixes.map { it.id to it.items.size })
        assertEquals(MixKind.BECAUSE, back.mixes[1].kind)
        assertEquals("Coldplay", back.mixes[1].artist)
        assertNull(HomeSync.parse("p", text, mixes[0].items))      // songs missing: still being written
        assertNull(HomeSync.parse("p", "just a playlist", emptyList()))
    }

    @Test fun theDesktopsDescriptionReadsHere() {
        // As homesync.js writes it: hyphens in an id, no artist, a kind this phone makes too.
        val text = "Verza keeps your Home here, so every device you sign in on shows the same one. verza-home " +
            """{"v":1,"at":$now,"s":[{"id":"lb-jams","k":"listenbrainz","t":"Weekly Jams","s":"x","at":$now,"n":1},{"id":"release","k":"release","t":"Release Radar","s":"y","at":$now,"n":1}]}"""
        val home = HomeSync.parse("p", text, listOf(song("a"), song("b")))!!
        assertEquals(listOf("lb_jams" to MixKind.LISTENBRAINZ, "release" to MixKind.RELEASE_RADAR), home.mixes.map { it.id to it.kind })
    }

    @Test fun tooManyMixesForADescriptionLeaveTheLastOnesOut() {
        val many = (0 until 60).map { CuratedMix("genre_$it", MixKind.GENRE, "Genre $it", "From Oasis, Blur and more like them", listOf(song("s")), now) }
        val (text, count) = HomeSync.head(many, now)
        assertTrue(text.length <= 3000 && count in 11..59)
    }
}
