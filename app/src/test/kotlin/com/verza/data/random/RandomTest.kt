package com.verza.data.random

import com.verza.data.Song
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** The desktop's scripts/test-random.cjs runs the same cases. */
class RandomTest {
    private val some = (0..7).map { Genre("e$it", "English") } + listOf(Genre("h0", "Hindi"), Genre("h1", "Hindi"), Genre("s0", "Spanish"))
    private val art = "https://lh3.googleusercontent.com/x=w120-h120"
    private val frame = "https://i.ytimg.com/vi/x/hqdefault.jpg"
    private fun song(id: String, title: String, artist: String, seconds: Int = 200, art: String = this.art) = Song(id, title, artist, art = art, durationMs = seconds * 1000L)

    @Test fun `only the languages asked for, each as likely`() {
        val langs = (0 until 4000).groupingBy { Mix.pick(some, listOf("English", "Hindi"), emptyList()).lang }.eachCount()
        assertEquals(setOf("English", "Hindi"), langs.keys)
        assertTrue(abs(langs.getValue("Hindi") - 2000) < 200)
        assertEquals("English", Mix.pick(some, emptyList(), emptyList()).lang)
    }

    @Test fun `a genre waits for most of the others in its language`() {
        val recent = ArrayList<String>()
        repeat(300) {
            val g = Mix.pick(some, listOf("English"), recent)
            assertTrue(g.name !in recent.takeLast(6))
            recent += g.name
        }
        assertNotEquals("h0", Mix.pick(some, listOf("Hindi"), listOf("h0", "e1", "e2")).name)
        assertEquals("s0", Mix.pick(some, listOf("Spanish"), listOf("s0")).name)
    }

    @Test fun `from each playlist in turn`() {
        val a = (0 until 20).map { song("a$it", "A$it", "one$it") }
        val b = (0 until 20).map { song("b$it", "B$it", "two$it") }
        val got = Mix.mix(listOf(a, b), emptySet(), 20)
        assertEquals(20, got.size)
        assertTrue(got.withIndex().all { (i, s) -> s.id[0] == "ab"[i % 2] })
    }

    @Test fun `not what was given, nor the same song under another id`() =
        assertEquals(1, Mix.mix(listOf(listOf(song("1", "One", "x"), song("2", "Two", "y"), song("3", "Two (Remastered)", "Y"))), setOf("1"), 9).size)

    @Test fun `one artist spread out, and no more than three times`() {
        val got = Mix.mix(listOf((0 until 12).map { song("m$it", "M$it", "Same") } + (0 until 12).map { song("r$it", "R$it", "r$it") }), emptySet(), 14)
        assertEquals(14, got.size)
        val at = got.indices.filter { got[it].artist == "Same" }
        assertEquals(3, at.size)
        assertTrue(at.zipWithNext().all { (x, y) -> y - x > 3 })
    }

    @Test fun `songs first, uploads only to fill in, nothing too short, too long or someone else's take`() {
        val list = listOf(song("u", "Upload", "a", art = frame), song("s", "Song", "b"), song("short", "S", "c", 20), song("long", "L", "d", 4000), song("k", "Song (Karaoke Version)", "e"))
        assertEquals(listOf("s", "u"), Mix.mix(listOf(list), emptySet(), 5).map { it.id })
        assertEquals(listOf("s"), Mix.mix(listOf(list), emptySet(), 1).map { it.id })
    }

    @Test fun `the list itself`() {
        val genres = Json { ignoreUnknownKeys = true }.decodeFromString<List<Genre>>(File("src/main/assets/random-genres.json").readText())
        val umbrella = Regex("^(pop|rock|hip hop|rap|jazz|metal|country|folk|electronic|dance|house|techno|soul|r&b|reggae|blues|classical|indie|punk|latin|k-pop|j-pop|bollywood)$", RegexOption.IGNORE_CASE)
        assertEquals(genres.size, genres.distinctBy { it.name }.size)
        for (g in genres) assertTrue(g.name, !umbrella.matches(g.name) && g.lists.isNotEmpty() && g.covers.size >= 8 && g.q.isNotEmpty() && g.shape.isNotEmpty() && g.hue in 0..359)
        for (l in LANGS) assertTrue(l, genres.count { it.lang == l } >= 6)
    }
}
