package com.verza.data.year

import com.verza.data.mixes.PlayWithSong
import com.verza.data.mixes.Taste
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Your year in music (Year), the desktop's cases (scripts/test-year.cjs); keep the two in step. */
class YearTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(month: Int, day: Int, hour: Int, year: Int = 2026) = LocalDateTime.of(year, month, day, hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun listen(title: String, artist: String, playedAt: Long, sec: Int, id: String = title.take(11).padEnd(11, '_')) =
        PlayWithSong(id, title, artist, "art:$title", playedAt, sec * 1000L)

    @Test fun namesAreTheOnesTheAppShows() {
        assertEquals("Oasis", Taste.cleanArtist("Oasis • 9.4M views • 4:07"))
        assertEquals("Calvin Harris", Taste.cleanArtist("Calvin Harris, Dua Lipa"))
        assertEquals("Simon & Garfunkel", Taste.cleanArtist("Simon & Garfunkel"))
        assertEquals("Drake", Taste.cleanArtist("Drake feat. Rihanna"))
    }

    @Test fun aCommaInANameIsOneActWhenItsTheWholeBylineOfThreeSongs() {
        val whole = Taste.wholeNames(listOf("See You Again", "EARFQUAKE", "Yonkers").map { "Tyler, The Creator" to it } + ("Calvin Harris, Dua Lipa" to "One Kiss"))
        assertEquals(setOf("tyler, the creator"), whole)
        assertEquals("Tyler, The Creator", Taste.cleanArtist("Tyler, The Creator feat. Kali Uchis", whole))
        assertEquals("Calvin Harris", Taste.cleanArtist("Calvin Harris, Dua Lipa", whole))
    }

    @Test fun aYearFromItsListens() {
        val ls = listOf(
            listen("Yellow", "Coldplay", at(1, 1, 23), 200),
            listen("Coldplay - Yellow (Official Video)", "Coldplay", at(1, 2, 23), 180, id = "yellowvideo"),   // the same song, as its video
            listen("Yellow", "Coldplay", at(1, 3, 23), 10),                                                       // skipped: time, but no play
            listen("Clocks", "Coldplay", at(1, 3, 22), 200),
            listen("Nights", "Frank Ocean", at(6, 9, 14), 300),
            listen("Old", "Someone", at(12, 31, 9, year = 2025), 100),                                            // last year
        )
        val s = Year.summarize(ls, 2026, zone)
        assertEquals(Math.round((200 + 180 + 10 + 200 + 300) / 60.0).toInt(), s.minutes)
        assertEquals(4, s.plays)
        assertEquals(3, s.songsCount)
        assertEquals("Yellow", s.topSongs[0].title)
        assertEquals(2, s.topSongs[0].plays)
        assertEquals("Coldplay", s.topArtists[0].name)
        assertEquals(2, s.topArtists[0].songs)
        assertEquals("art:Yellow", s.topArtists[0].art)
        assertEquals(2, s.artistsCount)
        assertEquals(3, s.streak)                                    // the 1st, 2nd and 3rd of January
        assertEquals(LocalDate.of(2026, 6, 9), s.bigDay!!.day)       // Nights, five minutes
        assertEquals(5, s.bigDay!!.minutes)
        assertEquals("late", s.daypart)
        assertEquals("Yellow", s.first!!.title)
        assertFalse(s.enough)                                         // under an hour: not enough to show
        // The year's playlists: each month's most played, the part of the day's, the top artists' a song each in turn.
        assertEquals(listOf("Yellow", "Clocks", "Nights"), s.lists.months.map { it.title })
        assertEquals(listOf("Yellow", "Clocks"), s.lists.part.map { it.title })
        assertEquals(listOf("Yellow", "Nights", "Clocks"), s.lists.artists.map { it.title })
        assertEquals(7, s.lists.months[0].minutes)
    }

    @Test fun howOldTheMusicIsIsTheMedianYearByMinutesOnlyWithMostOfItDated() {
        fun t(minutes: Int) = Year.SongTotal("i", "t", "a", null, 1, minutes)
        val dated = listOf(t(50), t(30), t(10), t(10), t(5))
        val era = Year.eraOf(dated, listOf(2016, 2000, 2020, 1975, 0), 2026)!!
        assertEquals(2016, era.year)
        assertEquals(26, era.age)
        assertEquals(1975, era.oldest)
        assertEquals(2010, era.decades[0].first)
        assertNull(Year.eraOf(dated, listOf(2016, 0, 0, 0, 0), 2026))
    }

    @Test fun howWellKnownFromYouTubesMonthlyAudience() {
        assertEquals(5_560_000L, Year.audienceIn("Artist • 5.56M monthly audience"))
        assertEquals(547_000_000L, Year.audienceIn("Artist • 547M monthly audience"))
        assertEquals(1_200_000_000L, Year.audienceIn("Artist • 1.2B monthly audience"))
        assertEquals(950_000L, Year.audienceIn("Artist • 950K subscribers"))
        assertEquals(0L, Year.audienceIn("Artist"))
        fun a(name: String) = Year.ArtistTotal(name, 100, 10, 3, null)
        val artists = listOf(a("Big"), a("Mid"), a("Tiny"))
        val ms = Year.mainstreamOf(artists, listOf(300_000_000L, 5_000_000L, 100_000L))!!
        assertTrue("score ${ms.score}", ms.score in 41..59)
        assertEquals("Tiny" to 100_000L, ms.niche)
        assertNull(Year.mainstreamOf(artists, listOf(300_000_000L, 200_000_000L, 100_000_000L))!!.niche)
        assertNull(Year.mainstreamOf(artists, listOf(20_000_000L, -1L, null)))
    }

    @Test fun theKindOfListenerIsTheStrongestSign() {
        fun sum(artistMinutes: Int, songPlays: Int, artists: Int = 60) = Year.Summary(
            2026, 1000, 400, 300, artists, 100, 5, null, null,
            listOf(Year.SongTotal("s", "Song", "A", null, songPlays, 10)), listOf(Year.ArtistTotal("A", artistMinutes, 10, 3, null)),
            List(24) { 0 }, "evening", 0.3, true,
        )
        assertEquals("devotee", Year.typeOf(sum(400, 10), null, null, 2026))
        assertEquals("replayer", Year.typeOf(sum(100, 80), null, null, 2026))
        assertEquals("explorer", Year.typeOf(sum(100, 10, artists = 200), null, null, 2026))
        assertEquals("allrounder", Year.typeOf(sum(100, 10), null, null, 2026))
    }

    @Test fun genresAreEachArtistsWeightedByTimeRolledUp() {
        val g = Year.genresOf(
            listOf(Year.ArtistTotal("A", 300, 1, 1, null), Year.ArtistTotal("B", 100, 1, 1, null)),
            listOf(listOf(Taste.Tag("indie pop", 5), Taste.Tag("dream pop", 2)), listOf(Taste.Tag("hip hop", 3))),
        )!!
        assertEquals("pop", g.genre)
        assertEquals("indie pop", g.subGenre)
        assertEquals("pop", g.top[0].first)
        assertEquals(1.0, g.top.sumOf { it.second }, 1e-9)
    }

    @Test fun theYearShownIsThisOneInDecember() {
        assertEquals(2026, Year.shown(LocalDate.of(2026, 12, 4)))
        assertEquals(2026, Year.shown(LocalDate.of(2027, 1, 10)))
        assertEquals(2026, Year.shown(LocalDate.of(2027, 7, 1)))
        assertTrue(Year.inSeason(LocalDate.of(2027, 1, 10)))
        assertFalse(Year.inSeason(LocalDate.of(2027, 2, 1)))
    }
}
