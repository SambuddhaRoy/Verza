package com.verza.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.verza.data.sources.Source
import com.verza.data.youtube.Quality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

// The old app's settings file, so an update keeps every setting. Keys are the old names.
private val Context.store by preferencesDataStore(name = "verza_settings")

private val json = Json { ignoreUnknownKeys = true; isLenient = true }

/** One setting: read as a flow, read once, or written. */
open class Setting<T>(private val context: Context, private val key: Preferences.Key<T>, private val default: T) {
    // DataStore hands every reader all the settings whenever any one is written (the queue is, every
    // twenty seconds): only a change of this one counts. Without it the mixer took each repeat of
    // "Mix like a DJ is off" as it being turned off, and stopped a fade between songs halfway.
    val flow: Flow<T> = context.store.data.map { it[key] ?: default }.distinctUntilChanged()
    suspend fun get(): T = flow.first()
    suspend fun set(value: T) { context.store.edit { it[key] = value } }
}

/** A setting stored as JSON in a string, the way the old app kept lists. Unreadable reads as [default]. */
class JsonSetting<T>(context: Context, name: String, private val serializer: KSerializer<T>, private val default: T) {
    private val raw = Setting(context, stringPreferencesKey(name), "")
    val flow: Flow<T> = raw.flow.map { s -> if (s.isEmpty()) default else runCatching { json.decodeFromString(serializer, s) }.getOrDefault(default) }
    suspend fun get(): T = flow.first()
    suspend fun set(value: T) = raw.set(json.encodeToString(serializer, value))
}

class Settings(private val context: Context) {
    private fun bool(name: String, default: Boolean) = Setting(context, booleanPreferencesKey(name), default)
    private fun int(name: String, default: Int) = Setting(context, intPreferencesKey(name), default)

    val onboarded = bool("onboarding_completed", false)
    val resumeOnOpen = bool("resume_on_open", true)
    /** No silence between songs: the next song from its first sound, where this one's last is (Mixer). Was "Skip silence". */
    val skipSilence = bool("skip_silence", false)
    /** Mix like a DJ: one song into the next on the beat, with a DJ's moves (Mixer, Beats). */
    val mixDj = bool("mix_dj", false)
    /** How long a deck takes to be heard once told to play, as the mixer last learnt it (ms): at its own speed, and stretched. */
    val mixLeadMs = int("mix_lead_ms", 50)
    val mixLeadStretchedMs = int("mix_lead_stretched_ms", 70)
    /** 3D covers (data/deep/Deep.kt): a cover with layers moves as the phone tilts. On at first; off deletes the model. */
    val deepCovers = bool("deep_covers", true)
    /** A flick of the phone toward the computer plays there; one back toward you brings the computer's music here. */
    val flick = bool("flick", true)
    /** A flick that brings music here while something plays asks which to keep, instead of the new one winning. */
    val flickAsk = bool("flick_ask", false)
    /** The last tour of what an update brought that was seen (ui/signin/Tour.kt's TOUR). */
    val tourSeen = int("tour_seen", 0)
    /** The year whose story the first start of its season asked to see (ui/year). */
    val yearAsked = int("year_asked", 0)
    /** The year whose card was hidden from Home; Library and Settings still have it. */
    val yearHidden = int("year_hidden", 0)
    /** Fade into and out of each song, in seconds; 0 is off. */
    val fadeSeconds = int("crossfade_seconds", 0)
    /** Which of Standby's faces was last on show. */
    val standbyFace = int("standby_face", 0)

    val quality = Setting(context, stringPreferencesKey("audio_quality"), Quality.HIGH.name)
    /** The face (ui/look/Fonts.kt, face): "system", "inter", "serif", "mono", "condensed", or a picked file. */
    val font = Setting(context, stringPreferencesKey("font"), "system")
    /** The design (ui/look): "glass" or "expressive". Not "look", which the looks before 2.6.1 kept their choice in. */
    val design = Setting(context, stringPreferencesKey("design"), "glass")
    /** The last cover's colours, ARGB, comma-separated: the app opens in them rather than redrawing once the cover loads. */
    val lastSwatches = Setting(context, stringPreferencesKey("last_swatches"), "")

    // The sound: equaliser, bass and loudness, kept as the old app kept them.
    val eqOn = bool("eq_enabled", false)
    /** Millibels per band, in the device's band order. */
    val eqBands = JsonSetting(context, "eq_band_levels", ListSerializer(Int.serializer()), emptyList())
    /** An EqPreset name, or empty for the listener's own curve. */
    val eqPreset = Setting(context, stringPreferencesKey("eq_preset"), "")
    val bass = int("bass_strength", 0)
    /** Each song at YouTube's level (DeckSink). On at first, as YouTube Music has it; the old flat lift's key is left behind. */
    val loudness = bool("even_out_loudness", true)

    val sources = JsonSetting(context, "addon_sources", ListSerializer(Source.serializer()), emptyList())
    val sourcesOnMobileData = bool("addons_on_mobile_data", false)

    val saveSearchHistory = bool("save_search_history", true)
    val searchHistory = JsonSetting(context, "search_history", ListSerializer(String.serializer()), emptyList())

    /** What Discovery radio has offered, oldest first. */
    val discoveryServed = JsonSetting(context, "discovery_served", ListSerializer(String.serializer()), emptyList())
    /** Random (data/random): the languages it picks from, the genres that came up and the songs given, oldest first. */
    val randomLangs = JsonSetting(context, "random_langs", ListSerializer(String.serializer()), listOf("English"))
    val randomRecent = JsonSetting(context, "random_recent", ListSerializer(String.serializer()), emptyList())
    val randomGiven = JsonSetting(context, "random_given", ListSerializer(String.serializer()), emptyList())
    val savedQueue = JsonSetting(context, "saved_queue", SavedQueue.serializer(), SavedQueue())
    /** A folder the listener chose for downloads (a tree URI), or empty for Music/Verza. */
    val downloadFolder = Setting(context, stringPreferencesKey("download_tree_uri"), "")
    /** The Soulseek account downloads come from first, or empty. The password is in filesDir/soulseek. */
    val soulseekUser = Setting(context, stringPreferencesKey("soulseek_user"), "")
    /** Downloads as FLAC from Soulseek (when signed in) rather than YouTube's smaller AAC. */
    val losslessDownloads = bool("lossless_downloads", false)
    /** Downloads from before Artist/Album folders have been moved into them (Downloads.sortEarlier). */
    val downloadsSorted = bool("downloads_sorted", false)
    /** The downloads and phone-music steps of the welcome were shown; an update shows them once too. */
    val musicSetUp = bool("music_set_up", false)
    /** This phone, as computers with Verza Connect know it. */
    val connectId = Setting(context, stringPreferencesKey("connect_id"), "")
}

/** The queue as it was, so the app reopens where it left off. The old app's format. */
@kotlinx.serialization.Serializable
data class SavedQueue(val tracks: List<SavedTrack> = emptyList(), val index: Int = 0, val positionMs: Long = 0)

@kotlinx.serialization.Serializable
data class SavedTrack(val videoId: String, val title: String, val artist: String, val artworkUrl: String? = null, val durationMs: Long = 0) {
    fun toSong() = Song(videoId, title, artist, art = artworkUrl, durationMs = durationMs)
}

fun Song.toSaved() = SavedTrack(id, title, artist, art, durationMs)
