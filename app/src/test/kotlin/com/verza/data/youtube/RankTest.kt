package com.verza.data.youtube

import com.verza.data.Card
import com.verza.data.Song
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How search results are put in order; the desktop's scripts/test-search.cjs runs the same cases. */
class RankTest {
    private fun song(title: String, artist: String, plays: Double? = null, label: String = "Song") =
        Hit(Card(title, "$label • $artist", song = Song(title + artist, title, artist)), artist, size = plays)
    private fun artist(title: String, fans: Double) = Hit(Card(title, "Artist", page = "UC$title"), size = fans)
    private fun album(title: String, by: String) = Hit(Card(title, "Album • $by", page = "MPRE$title$by"), by)
    private fun names(l: List<Hit>) = l.map { it.card.title }
    private fun has(q: String, s: String) = covers(asked(q), s) == 1.0
    private fun section(l: List<com.verza.data.Section>, title: String) = l.firstOrNull { it.title == title }?.cards.orEmpty().map { it.title }

    @Test fun matching() {
        assertTrue(has("jay z", "JAŸ-Z"))
        assertTrue(has("jay-z", "JAY-Z"))
        assertTrue(has("acdc", "AC/DC"))
        assertTrue(has("pink", "P!nk"))
        assertTrue(has("asap rocky", "A\$AP Rocky"))
        assertTrue(has("kendrik lamar", "Kendrick Lamar"))
        assertTrue(has("kany", "Kanye West"))
        assertTrue(has("the weeknd", "Weeknd"))
        assertFalse(has("drake", "Jake"))
        assertFalse(has("sza", "Snooze"))
    }

    private val nights = listOf(song("Nights", "Frank Ocean", 185e6), song("Passionfruit", "Drake", 577e6), song("CITY NIGHTS", "BLONDE SUPPERMACY", 874e3), song("Provider", "Frank Ocean", 25e6), song("Theme From New York", "Frank Sinatra", 136e6))

    @Test fun whatDoesntMatchIsGone() =
        assertEquals(listOf("Nights", "Provider"), names(rank("nights frank ocean", nights, Filter.SONGS)))

    @Test fun anArtistsNameIsTheirPage() {
        val kanye = artist("Kanye West", 338e6)
        val found = mapOf(
            Filter.SONGS to listOf(song("LEGACY (feat. North West)", "PIXY & North West", 37e6), song("Stronger", "Kanye West", 775e6), song("Slow Jamz", "Twista & Kanye West", 43e6), song("Kanye West", "Someone Else", 60e6)),
            Filter.ARTISTS to listOf(kanye, artist("Travis Scott", 124e6), artist("Kid Cudi", 36e6)),
            Filter.ALBUMS to listOf(album("Graduation", "Kanye West"), album("Lullaby Versions of Kanye West", "Twinkle")),
        )
        val page = arrange("kanye west", found, kanye)
        assertEquals("Top result", page.first().title)
        assertEquals(listOf("Kanye West"), section(page, "Top result"))
        assertEquals(emptyList<String>(), section(page, "Artists"))
        assertEquals(listOf("Stronger", "Slow Jamz", "Kanye West"), section(page, "Songs").take(3))
        assertEquals(listOf("Graduation", "Lullaby Versions of Kanye West"), section(page, "Albums"))
        // Even when YouTube offers no top result.
        assertEquals("UCKanye West", arrange("kanye west", found, null).first().cards.single().page)
    }

    @Test fun aVideoGivesWayToItsSong() {
        val page = arrange("nights frank ocean", mapOf(Filter.SONGS to nights, Filter.ARTISTS to listOf(artist("Frank Ocean", 28e6))), song("Nights", "Frank Ocean", label = "Video"))
        assertTrue(page.first().cards.single().subtitle.startsWith("Song"))
        assertEquals(listOf("Frank Ocean"), section(page, "Artists"))
        assertFalse("Nights" in section(page, "Songs"))
    }

    @Test fun aLineOfASong() {
        val hello = song("Hello", "Adele", 3e9)
        val page = arrange("hello from the other side", mapOf(Filter.SONGS to listOf(hello, song("Hello From The Other Side", "WITAK", 100.0))), hello)
        assertEquals("Adele", page.first().cards.single().song!!.artist)
    }

    @Test fun nothingMatching() {
        assertEquals(listOf("Zaroori Tha", "Khat"), names(rank("sad songs", listOf(song("Zaroori Tha", "Rahat"), song("Khat", "Navjot")), Filter.SONGS)))
        assertTrue("केसरिया" in names(rank("kesariya", listOf(song("Kesariya", "Arijit Singh"), song("केसरिया", "Arijit Singh")), Filter.SONGS)))
    }

    @Test fun lesserThings() {
        assertEquals(listOf("The Yellow Diary"), section(arrange("yellow", mapOf(Filter.ARTISTS to listOf(artist("Yellow Gas Station", 3.0), artist("The Yellow Diary", 485e3))), null), "Artists"))
        assertEquals(listOf("Creep", "Creep (Karaoke Version)"), names(rank("creep radiohead", listOf(song("Creep (Karaoke Version)", "Radiohead"), song("Creep", "Radiohead")), Filter.SONGS)))
    }

    /** Episodes and fans' profiles are left out. */
    @Test fun aMixedSearch() {
        fun runs(s: String) = s.split(" • ").joinToString(""",{"text":" • "},""") { """{"text":"$it"}""" }
        fun row(title: String, line: String, id: String) = """{"musicResponsiveListItemRenderer":{"flexColumns":[""" +
            listOf(title, line).joinToString { """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[${runs(it)}]}}}""" } + """],"navigationEndpoint":{"browseEndpoint":{"browseId":"$id"}}}}"""
        val found = parseMixed(Json.parseToJsonElement("[" + listOf(
            row("Travis Scott", "Artist • 124M monthly audience", "UC1"), row("Graduation", "Album • Kanye West • 2007", "MPREb1"), row("Mercy", "Single • Kanye West • 2012", "MPREb2"),
            row("Kanye West - Greatest Hits", "Playlist • Mopishfool • 1.4M views", "VLPL1"), row("kanye", "Profile • @kanye", "UC2"), row("Tweets", "Episode • Apr 30, 2018", "MPED1"),
        ).joinToString() + "]"))
        assertEquals(listOf(listOf("Travis Scott"), listOf("Graduation", "Mercy"), listOf("Kanye West - Greatest Hits")), listOf(Filter.ARTISTS, Filter.ALBUMS, Filter.PLAYLISTS).map { names(found[it].orEmpty()) })
        assertEquals("Kanye West", found.getValue(Filter.ALBUMS).first().by)
        assertEquals(124e6, found.getValue(Filter.ARTISTS).single().size!!, 1.0)
    }

    @Test fun counts() {
        assertEquals(1.4e9, countIn("1.4B plays")!!, 1.0)
        assertEquals(338e6, countIn("Artist 338M monthly audience")!!, 1.0)
        assertEquals(null, countIn("Graduation"))
    }

    @Test fun theRestOfAShelf() {
        fun shelf(title: String, more: String, tile: String) = """{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"$title"}]}$more}},"contents":[$tile]}}"""
        val tile = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Graduation"}]},"subtitle":{"runs":[{"text":"2007"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"MPREa"}}}}"""
        val more = ""","moreContentButton":{"buttonRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"MPADUCx","params":"all"}}}}"""
        val sections = parseSections(Json.parseToJsonElement("[${shelf("Albums", more, tile)},${shelf("Featured on", "", tile)}]"))
        assertEquals(listOf("MPADUCx?all", null), sections.map { it.more })
        // The top songs are a shelf of another kind, and stay at the top.
        val song = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"abcdefghijk"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Stronger"}]}}}]}}"""
        val songs = """{"musicShelfRenderer":{"title":{"runs":[{"text":"Top songs"}]},"contents":[$song]}}"""
        assertEquals(listOf("Top songs", "Albums"), parseSections(Json.parseToJsonElement("[$songs,${shelf("Albums", more, tile)}]")).map { it.title })
    }
}
