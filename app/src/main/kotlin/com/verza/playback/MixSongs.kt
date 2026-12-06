package com.verza.playback

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import com.verza.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * What Beats makes of each song, for Mix like a DJ and No silence between songs: its file decoded to a
 * small mono copy and looked at once, in the background, a song at a time. A song from the network is
 * fetched whole first, and the player then plays that file (Resolver asks [file]), so a song is fetched
 * once, not once to look at and again to play.
 */
class MixSongs(
    private val context: Context,
    private val http: OkHttpClient,
    /** Where the player would play a song from: a file on the phone, or a URL. */
    private val whereIs: suspend (id: String, hint: Uri) -> String?,
) {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "mix-songs").apply { priority = Thread.MIN_PRIORITY } }
    private val scope = CoroutineScope(SupervisorJob() + worker.asCoroutineDispatcher())
    private val results = ConcurrentHashMap<String, Beats.Song>()
    private val tried = ConcurrentHashMap.newKeySet<String>()
    private val order = ArrayDeque<String>()
    private val files = ConcurrentHashMap<String, File>()
    private val dir = File(context.cacheDir, "mix").apply { mkdirs(); listFiles()?.forEach { it.delete() } }

    val filesDir: File get() = context.filesDir

    /** What's known of a song, or null until it's been looked at (or couldn't be). */
    fun result(id: String): Beats.Song? = results[id]

    /** A song fetched for looking at, which the player plays in place of the network. */
    fun file(id: String): String? = files[id]?.takeIf { it.exists() }?.path

    /** The songs worth looking at now (the one playing and the next): one skipped past isn't fetched. */
    @Volatile private var now: Set<String> = emptySet()
    fun keep(ids: Set<String>) { now = ids }

    /** Looks at the song at [uri] (a queued item's) if it hasn't been. */
    fun want(id: String, uri: Uri) {
        if (!tried.add(id)) return
        scope.launch {
            val song = runCatching { look(id, uri) }.onFailure { if (BuildConfig.DEBUG) Log.w(TAG, "couldn't look at $id: $it") }.getOrNull()
            if (song != null) synchronized(order) {
                results[id] = song
                order.addLast(id)
                while (order.size > 8) { val old = order.removeFirst(); results.remove(old); tried.remove(old) }
            } else tried.remove(id)   // a later want tries again (the network may be back)
        }
    }

    private suspend fun look(id: String, uri: Uri): Beats.Song? {
        if (id !in now) return null
        val where = whereIs(id, uri) ?: return null
        val local = when {
            where.startsWith("http://") || where.startsWith("https://") -> fetch(id, where) ?: return null
            else -> where
        }
        val t0 = System.nanoTime()
        val (pcm, rate) = decode(local) ?: return null
        val song = Beats.analyse(pcm, rate)
        if (BuildConfig.DEBUG) Log.d(TAG, "$id: ${pcm.size / rate}s at $rate Hz in ${(System.nanoTime() - t0) / 1_000_000} ms, " +
            "intro ${song.intro?.bpm?.toInt()} ${Beats.steady(song.intro)}, outro ${song.outro?.bpm?.toInt()} ${Beats.steady(song.outro)}")
        return song
    }

    /**
     * The whole file into the cache, kept while it's one of the last few songs. In ranges of 2 MB, as
     * yt-dlp asks: YouTube slows a file asked for whole to about the speed it plays at.
     */
    private fun fetch(id: String, url: String): String? {
        files[id]?.takeIf { it.exists() }?.let { return it.path }
        val out = File(dir, id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64) + ".part")
        out.outputStream().use { o ->
            var at = 0L
            var total = -1L
            while (total < 0 || at < total) {
                val req = Request.Builder().url(url).header("Range", "bytes=$at-${at + CHUNK - 1}").build()
                http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return null
                    val body = r.body ?: return null
                    // "bytes 0-2097151/4048213": the whole size; a server that ignores ranges sends it all.
                    total = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                        ?: if (r.code == 200) body.contentLength().takeIf { it > 0 } ?: Long.MAX_VALUE else return null
                    if (total > MAX_BYTES) return null
                    val got = body.byteStream().use { it.copyTo(o) }
                    if (got == 0L) return null
                    at += got
                    if (r.code == 200) total = at   // not ranged: that was all of it
                }
            }
        }
        val done = File(dir, out.name.removeSuffix(".part"))
        if (!out.renameTo(done)) return null
        files[id] = done
        // Only the last few: the one playing, the next, and one either side.
        synchronized(files) {
            val all = dir.listFiles()?.filter { !it.name.endsWith(".part") }?.sortedBy { it.lastModified() }.orEmpty()
            for (f in all.dropLast(KEEP)) { files.entries.removeIf { it.value == f }; f.delete() }
        }
        return done.path
    }

    /** The file as mono 16-bit, at its rate over a whole step down to about 22 kHz, as mix.rs makes it. */
    private fun decode(where: String): Pair<ShortArray, Int>? {
        val ex = MediaExtractor()
        try {
            if (where.startsWith("content://") || where.startsWith("file://")) ex.setDataSource(context, Uri.parse(where), null) else ex.setDataSource(where)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var float = false
                var k = maxOf(1, rate / 20_000)
                var out = ShortArray(1 shl 20)
                var n = 0
                var acc = 0.0; var accN = 0
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                while (true) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            val size = ex.readSampleData(buf, 0)
                            if (size < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { codec.queueInputBuffer(i, 0, size, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = codec.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                        k = maxOf(1, rate / 20_000)
                    } else if (o >= 0) {
                        val buf = codec.getOutputBuffer(o)!!.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        val bytes = if (float) 4 else 2
                        val frames = info.size / (bytes * channels)
                        for (fr in 0 until frames) {
                            var v = 0.0
                            for (c in 0 until channels) {
                                val at = info.offset + (fr * channels + c) * bytes
                                v += if (float) buf.getFloat(at).toDouble() else buf.getShort(at) / 32768.0
                            }
                            acc += v / channels; accN++
                            if (accN == k) {
                                if (n == out.size) out = out.copyOf(out.size * 2)
                                out[n++] = (acc / k * 32767).toInt().coerceIn(-32768, 32767).toShort()
                                acc = 0.0; accN = 0
                            }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
                if (n < rate / k * 10) return null   // under ten seconds: nothing to mix on
                return out.copyOf(n) to rate / k
            } finally { runCatching { codec.stop() }; codec.release() }
        } finally { ex.release() }
    }

    fun close() { scope.cancel(); worker.shutdown() }

    private companion object {
        const val TAG = "VerzaMix"
        const val KEEP = 4
        const val MAX_BYTES = 300L * 1024 * 1024
        const val CHUNK = 2L * 1024 * 1024
    }
}
