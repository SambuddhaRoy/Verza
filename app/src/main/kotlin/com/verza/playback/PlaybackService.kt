package com.verza.playback

import android.app.PendingIntent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.verza.MainActivity
import com.verza.R
import com.verza.data.Song
import com.verza.data.toSaved
import com.verza.graph
import com.verza.widget.NowPlayingWidgetUpdater
import com.verza.widget.WidgetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * The player, living in the service so it plays on with no screen open. It also records what
 * plays: Recent, the listening time Your Sound counts, and the queue to reopen with.
 *
 * Two players, two decks: the session has one, and the other takes the next song when one song is mixed
 * or faded into the next (Mixer), the session moving over to it as it starts. Only the session's deck's
 * events count; the other is the mixer's.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private lateinit var decks: Array<ExoPlayer>
    private lateinit var sinks: Array<DeckSink>
    private var activeDeck = 0
    /** The deck the session has: the one playing, as far as anyone outside the mixer knows. */
    private val player: ExoPlayer get() = decks[activeDeck]
    private lateinit var session: MediaLibrarySession
    private lateinit var resolver: Resolver
    private lateinit var mixSongs: MixSongs
    private lateinit var mixer: Mixer
    private val attributes = AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var mixDj = false
    private var noSilence = false
    private var fadeSeconds = 0
    /** Settings' Loudness: every song at YouTube's level, by its own figure. */
    private var evenOut = false

    // How long the current song has actually played, for Your Sound.
    private var listening: String? = null
    private var listenedMs = 0L
    private var playingSince = 0L
    private var failuresInARow = 0
    /** Songs given a second look after a failure, until something plays. */
    private val retried = HashSet<String>()

    override fun onCreate() {
        super.onCreate()
        val graph = graph
        resolver = Resolver(graph)
        mixSongs = MixSongs(this, graph.http) { id, hint -> resolver.where(id, hint) }
        resolver.local = mixSongs::file
        resolver.heard = { scope.launch { levels(0); levels(1) } }
        val upstream = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(graph.http))
        // One audio session for both decks, so the equaliser is on whichever is playing.
        val audioSession = Util.generateAudioSessionIdV21(this)
        val made = arrayOfNulls<DeckSink>(2)
        decks = Array(2) { i ->
            val renderers = object : DefaultRenderersFactory(this) {
                override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
                    super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)?.let { DeckSink(it).also { s -> made[i] = s } }
            }
            ExoPlayer.Builder(this, renderers)
                .setMediaSourceFactory(DefaultMediaSourceFactory(ResolvingDataSource.Factory(upstream, resolver)))
                .setAudioAttributes(attributes, i == 0)
                .setHandleAudioBecomingNoisy(i == 0)
                .build()
                .also { it.audioSessionId = audioSession; it.addListener(Events(i)) }
        }
        sinks = Array(2) { made[it]!! }

        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) })
        val open = PendingIntent.getActivity(this, 0, android.content.Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaLibrarySession.Builder(this, decks[0], Callback())
            .setSessionActivity(open)
            // Covers for the notification and lock screen through the app's own client.
            .setBitmapLoader(DataSourceBitmapLoader(MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor()), OkHttpDataSource.Factory(graph.http)))
            .build()

        scope.launch { graph.sourceList.collect { resolver.forgetSources() } }
        scope.launch { sleepFade() }
        // The listener's sound, on the decks' audio session.
        graph.effects.bind(audioSession)
        // One song into the next: the settings as they change, and the mixer's own loop.
        // How long a deck takes to be heard once told to play, as last learnt: read in the background (a
        // blocking read here would hold up the service starting, and with it the first frame).
        val leads = doubleArrayOf(0.05, 0.07)
        scope.launch { leads[0] = graph.settings.mixLeadMs.get() / 1000.0; leads[1] = graph.settings.mixLeadStretchedMs.get() / 1000.0 }
        mixer = Mixer(
            scope, decks, sinks, mixSongs,
            active = { activeDeck }, swap = ::swapTo,
            dj = { mixDj }, noSilence = { noSilence }, fadeSeconds = { fadeSeconds }, endPause = ::endOfSong,
            leads = leads,
            learnt = { l -> scope.launch { graph.settings.mixLeadMs.set((l[0] * 1000).toInt()); graph.settings.mixLeadStretchedMs.set((l[1] * 1000).toInt()) } },
        )
        scope.launch { graph.settings.mixDj.flow.collect { mixDj = it; if (!it && !noSilence) mixer.cancel("turned off") else mixer.warm() } }
        scope.launch { graph.settings.skipSilence.flow.collect { noSilence = it; if (!it && !mixDj) mixer.cancel("turned off") else mixer.warm() } }
        scope.launch { graph.settings.fadeSeconds.flow.collect { fadeSeconds = it } }
        mixer.start()
        // A timer for the end of the song: the player pauses there itself.
        scope.launch {
            graph.player.sleep.collect {
                if (endOfSong()) mixer.cancel("the sleep timer stops at the end of this song")
                if (!mixer.busy) player.pauseAtEndOfMediaItems = endOfSong()
            }
        }
        scope.launch {
            val s = graph.settings
            kotlinx.coroutines.flow.combine(s.eqOn.flow, s.eqBands.flow, s.bass.flow) { on, bands, bass -> EqConfig(on, bands, bass) }
                .collect { graph.effects.apply(it) }
        }
        scope.launch { graph.settings.loudness.flow.collect { evenOut = it; levels(0); levels(1) } }
        scope.launch { while (true) { delay(20_000); saveQueue() } }
        // Downloaded artists' genres, looked up while online, for what plays when it isn't (playDownloads).
        // Known ones answer from the cache; a new download's artist is asked for as it arrives.
        scope.launch {
            graph.library.downloaded
                .map { s -> s.map { com.verza.data.mixes.Taste.cleanArtist(it.artist) }.filter(String::isNotEmpty).toSet() }
                .distinctUntilChanged()
                .collectLatest { all ->
                    // MusicBrainz is often busy for a second or two; a miss is asked again a little later.
                    var left = all.toList()
                    repeat(3) {
                        left = left.filter { !online() || runCatching { graph.genres.tagsFor(it) }.getOrNull() == null }
                        if (left.isEmpty()) return@collectLatest
                        delay(10_000)
                    }
                }
        }
    }

    /**
     * The deck's song and the next at their levels: YouTube's figure is how far above its playback level a
     * song is, so it's turned down by that, or up by at most 4 dB (the sink bends what would clip). A song
     * with no figure yet plays as it is, and moves when one comes.
     */
    private fun levels(deck: Int) {
        val p = decks[deck]
        fun at(i: Int): Float {
            if (!evenOut || i == C.INDEX_UNSET || i >= p.mediaItemCount) return 1f
            val db = resolver.loudness(p.getMediaItemAt(i).mediaId) ?: return 1f
            return Math.pow(10.0, (-db).coerceIn(-12f, 4f) / 20.0).toFloat()
        }
        sinks[deck].levelNow = at(p.currentMediaItemIndex)
        sinks[deck].levelNext = at(p.nextMediaItemIndex)
    }

    private fun endOfSong() = graph.player.sleep.value.let { it != null && it.atMs == null }

    /**
     * The session moves to the other deck, the next song already playing on it: it takes over audio
     * focus, headphones coming out, the sleep timer and the volume, and counts as the song changing.
     */
    private fun swapTo(i: Int) {
        val from = decks[activeDeck]; val to = decks[i]
        from.setAudioAttributes(attributes, false)
        from.setHandleAudioBecomingNoisy(false)
        activeDeck = i
        to.setAudioAttributes(attributes, true)
        to.setHandleAudioBecomingNoisy(true)
        to.pauseAtEndOfMediaItems = endOfSong()
        to.volume = from.volume
        session.player = to
        transitioned(to.currentMediaItem)
        widgets()
    }

    private inner class Events(private val deck: Int) : Player.Listener {
        private val mine get() = deck == activeDeck

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            levels(deck)
            if (!mine) return
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK || reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) mixer.cancel("another song chosen")
            transitioned(item)
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (mine && reason == Player.DISCONTINUITY_REASON_SEEK) mixer.cancel("a seek")
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (mine && events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED)) widgets()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!mine) return
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) graph.player.sleep.value = null
            if (!playWhenReady) mixer.cancel("paused")
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!mine) return
            if (isPlaying) { playingSince = SystemClock.elapsedRealtime(); failuresInARow = 0; retried.clear() } else countListen()
        }

        // A new queue, or shuffle turned on, changes which songs come next.
        override fun onTimelineChanged(timeline: Timeline, reason: Int) { levels(deck); if (mine) lookAhead() }
        override fun onShuffleModeEnabledChanged(enabled: Boolean) { levels(deck); if (mine) lookAhead() }
        override fun onRepeatModeChanged(repeatMode: Int) { levels(deck) }

        override fun onPlayerError(error: PlaybackException) {
            if (!mine) { mixer.cancel("the next song failed: " + error.errorCodeName); return }
            mixer.cancel("an error")
            val id = player.currentMediaItem?.mediaId ?: return
            // A source's file that won't play: the same song from YouTube, from the same spot.
            if (resolver.failed(id)) { player.prepare(); return }
            // Offline, a failure doesn't skip: that would walk the whole queue away while there's no
            // network. Downloads play instead, or with none it pauses.
            if (!online()) { player.currentMediaItem?.let(::playDownloads); return }
            // YouTube refuses a link now and then that it serves when asked again: one more look first.
            if (retried.add(id)) { player.prepare(); return }
            Toast.makeText(this@PlaybackService, "Couldn't play this song", Toast.LENGTH_SHORT).show()
            if (++failuresInARow < 3 && player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.play() }
        }
    }

    /**
     * Offline, the song that couldn't load gives way to downloads: those like it first (its artist, then
     * the most genres in common, as far as they were looked up while online), then the rest, shuffled.
     * They go in after it, so the queue is still there when the network comes back.
     */
    private fun playDownloads(failed: MediaItem) {
        val song = failed.toSong()
        if (song.onPhone) return
        scope.launch {
            val songs = graph.library.downloaded.first().filter { it.id != song.id }
            if (songs.isEmpty()) return@launch
            val shares = HashMap<String, Map<String, Double>>()
            for (a in songs.map { com.verza.data.mixes.Taste.cleanArtist(it.artist).lowercase() }.toSet() + com.verza.data.mixes.Taste.cleanArtist(song.artist).lowercase())
                shares[a] = graph.genres.knownTags(a)?.let { com.verza.data.mixes.Taste.genreShares(it.genres) }.orEmpty()
            val order = com.verza.data.mixes.Taste.likeFirst(songs, { it.artist }, song.artist, { shares[it].orEmpty() })
            // Something else was chosen meanwhile, or it played after all.
            if (player.currentMediaItem?.mediaId != song.id || player.playerError == null) return@launch
            val at = player.currentMediaItemIndex + 1
            player.addMediaItems(at, order.map(::item))
            player.seekTo(at, 0)
            player.prepare()
            player.play()
            Toast.makeText(this@PlaybackService, "You're offline. Playing your downloads", Toast.LENGTH_SHORT).show()
        }
    }

    /** A new song on the session's deck: what was heard of the last one, Recent, and what comes next. */
    private fun transitioned(item: MediaItem?) {
            countListen()
            listening = item?.mediaId
            item?.let {
                scope.launch(Dispatchers.IO) {
                    val song = it.toSong()
                    graph.library.played(song)
                    // A video's picture is a frame of it: Home's Recent showed Chris Martin's face for Viva La
                    // Vida. The same song on YouTube Music has the cover, so Recent keeps that instead.
                    if (!song.onPhone && !com.verza.data.isAlbumArt(song.art)) runCatching {
                        val key = com.verza.data.SameSong.key(com.verza.data.shownTitle(song.title, song.artist), song.artist)
                        graph.youtube.searchSongs("${com.verza.data.shownTitle(song.title, song.artist)} ${song.artist}").take(5)
                            .firstOrNull { f -> com.verza.data.isAlbumArt(f.art) && com.verza.data.SameSong.key(f.title, f.artist) == key }
                            ?.let { f -> graph.library.cover(song.id, f.art!!) }
                    }
                    // Its artist's genres, for the downloads that play like it if the network goes.
                    if (!song.onPhone && online()) com.verza.data.mixes.Taste.cleanArtist(song.artist).takeIf(String::isNotEmpty)?.let { a -> runCatching { graph.genres.tagsFor(a) } }
                }
            }
            lookAhead()
            saveQueue()
    }

    /** Adds the time the current song has played since it last started. */
    private fun countListen() {
        val id = listening ?: return
        if (playingSince > 0) listenedMs += SystemClock.elapsedRealtime() - playingSince
        playingSince = if (player.isPlaying) SystemClock.elapsedRealtime() else 0
        if (player.currentMediaItem?.mediaId != id) {
            val ms = listenedMs
            listenedMs = 0
            scope.launch(Dispatchers.IO) { graph.library.listened(id, ms) }
        }
    }

    /** The next songs in the order they'll play, looked up while this one plays. */
    private fun lookAhead() {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return
        val repeat = if (player.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else player.repeatMode
        var index = player.currentMediaItemIndex
        val next = ArrayList<android.net.Uri>()
        while (next.size < LOOK_AHEAD) {
            index = timeline.getNextWindowIndex(index, repeat, player.shuffleModeEnabled)
            // The end of the queue; or, repeating a short one, back round to where it started.
            if (index == C.INDEX_UNSET || index == player.currentMediaItemIndex) break
            player.getMediaItemAt(index).localConfiguration?.uri?.let(next::add) ?: break
        }
        resolver.lookAhead(next)
        mixer.warm()
    }

    /** The home-screen widgets show what plays; they can't watch the player themselves. */
    private fun widgets() {
        val m = player.mediaMetadata
        NowPlayingWidgetUpdater.publish(this, scope, WidgetState(m.title?.toString().orEmpty(), m.artist?.toString().orEmpty(), m.artworkUri?.toString(), player.isPlaying))
    }

    private fun saveQueue() {
        if (player.mediaItemCount == 0) return
        val songs = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).toSong() }
        val saved = com.verza.data.SavedQueue(songs.map { it.toSaved() }, player.currentMediaItemIndex, player.currentPosition)
        scope.launch(Dispatchers.IO) { graph.settings.savedQueue.set(saved) }
    }

    /**
     * The sleep timer, falling to silence and pausing. (Fading from one song into the next is the
     * mixer's now, a real overlap of the two on the decks.)
     */
    private suspend fun sleepFade() {
        while (true) {
            delay(120)
            val now = SystemClock.elapsedRealtime()
            var gain = 1f
            val sleep = graph.player.sleep.value
            if (sleep?.atMs != null) {
                val left = sleep.atMs - now
                if (left <= 0) { player.pause(); graph.player.sleep.value = null }
                else gain = minOf(gain, left.toFloat() / sleep.fadeMs)
            }
            gain = gain.coerceIn(0f, 1f)
            for (d in decks) if (d.volume != gain) d.volume = gain
        }
    }

    private fun online(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    override fun onGetSession(controller: MediaSession.ControllerInfo): MediaLibrarySession = session

    override fun onDestroy() {
        saveQueue()
        scope.cancel()
        mixer.stopLoop()
        mixSongs.close()
        resolver.close()
        graph.effects.bind(0)
        session.release()
        decks.forEach { it.release() }
        super.onDestroy()
    }

    private inner class Callback : MediaLibrarySession.Callback {
        /**
         * Items lose their URI crossing from a controller to the session, so it's made again from the
         * id here. Only this app may name a file on the phone: for anyone else an id is a YouTube id,
         * or an outside app could have the player open a file in this app's own storage.
         */
        override fun onAddMediaItems(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            items: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val ours = controller.packageName == packageName
            return Futures.immediateFuture(items.map { item ->
                val id = item.mediaId
                val uri = if (ours && (id.startsWith("content://") || id.startsWith("file://"))) android.net.Uri.parse(id)
                else item.mediaMetadata.let { placeholder(id.takeIf(::isVideoId) ?: "invalid", it.title.toString(), it.artist.toString(), it.durationMs ?: 0) }
                item.buildUpon().setUri(uri).build()
            }.toMutableList())
        }

        /**
         * Play pressed with nothing queued, from a widget, headphones or the system's media card after
         * the app was closed: the queue saved last time, where it stopped.
         */
        private var lastFolder: String? = null

        /** A folder's songs: YouTube ones only, since an id from outside can't name a file here. */
        private suspend fun songsIn(id: String): List<Song> {
            val library = graph.library
            val songs = when {
                id == "recent" -> library.recent.first()
                id == "liked" -> library.liked.first()
                id == "downloaded" -> library.downloaded.first()
                id.startsWith("pl:") -> id.removePrefix("pl:").toLongOrNull()?.let { library.playlist(it).first().songs }.orEmpty()
                else -> emptyList()
            }
            lastFolder = id
            return songs.filter { !it.onPhone }
        }

        private fun folder(id: String, title: String) = MediaItem.Builder().setMediaId(id)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build())
            .build()

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val saved = graph.settings.savedQueue.get()
            check(saved.tracks.isNotEmpty()) { "Nothing to resume" }
            MediaSession.MediaItemsWithStartPosition(saved.tracks.map { item(it.toSong()) }, saved.index.coerceIn(0, saved.tracks.lastIndex), saved.positionMs)
        }

        // What a car (Android Auto) browses: the library, as folders of songs.

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            // The system's media card asks for "recent" to offer picking up where you left off.
            Futures.immediateFuture(LibraryResult.ofItem(if (params?.isRecent == true) folder("last", "Verza") else folder("root", "Verza"), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val library = graph.library
            val items = when {
                parentId == "root" -> listOf(folder("recent", "Recently played"), folder("liked", "Liked songs"), folder("downloaded", "Downloaded"), folder("playlists", "Playlists"))
                parentId == "playlists" -> library.playlists.first().map { folder("pl:${it.playlist.id}", it.playlist.name) }
                // The song the saved queue stopped on, for the system's media card.
                parentId == "last" -> graph.settings.savedQueue.get().let { q -> listOfNotNull(q.tracks.getOrNull(q.index)?.toSong()?.let(::item)) }
                else -> songsIn(parentId).map(::item)
            }
            LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
        }

        /**
         * A song chosen in a folder plays with the rest of that folder after it, rather than alone.
         * Only one song arrives from the car, so its folder is found again by id.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val one = mediaItems.singleOrNull()?.mediaId
            val folder = lastFolder
            if (one == null || folder == null || controller.packageName == packageName) return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            return scope.future {
                val songs = songsIn(folder)
                val at = songs.indexOfFirst { it.id == one }
                if (at < 0) MediaSession.MediaItemsWithStartPosition(onAddMediaItems(mediaSession, controller, mediaItems).await(), startIndex, startPositionMs)
                else MediaSession.MediaItemsWithStartPosition(songs.map(::item), at, 0)
            }
        }
    }

    private companion object {
        const val LOOK_AHEAD = 3
        fun isVideoId(id: String) = id.length in 1..64 && id.all { it.isLetterOrDigit() || it == '_' || it == '-' }
    }
}

/** A queued item back as a song. */
fun MediaItem.toSong() = Song(
    id = mediaId,
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    album = mediaMetadata.albumTitle?.toString(),
    art = mediaMetadata.artworkUri?.toString(),
    durationMs = mediaMetadata.durationMs ?: 0,
)
