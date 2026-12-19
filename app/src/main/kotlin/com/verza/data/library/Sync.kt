package com.verza.data.library

import com.verza.data.Account
import com.verza.data.youtube.YouTube
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Sends the library's changes to the YouTube Music account: likes, and playlists made, renamed,
 * deleted, and songs added to or taken out of them. Each change was written down when it was made (`sync_ops`), so one made offline arrives later.
 * Oldest first, since they're things the listener did in order. A change that keeps failing is
 * dropped after six tries rather than retried on every launch for ever.
 */
class Sync(db: LibraryDb, private val youtube: YouTube, private val account: Account) {
    private val ops = db.sync()
    private val lists = db.playlists()
    private val running = Mutex()

    suspend fun flush() {
        if (!account.signedIn || running.isLocked) return
        running.withLock { send() }
    }

    /**
     * A link anyone can open for playlist [id]. Signed in, it's the playlist's copy on the account,
     * made there if it never was, given any song it's missing and made unlisted. Signed out, YouTube's
     * own list of the first 50 songs, which needs no account. Null when YouTube refuses or is out of reach.
     */
    suspend fun shareLink(id: Long): String? {
        val songs = lists.songIds(id).filterNot { it.startsWith("content://") || it.startsWith("file://") }
        if (!account.signedIn) return songs.takeIf { it.isNotEmpty() }?.let { "https://www.youtube.com/watch_videos?video_ids=" + it.take(50).joinToString(",") }
        return running.withLock {
            send()   // what's queued first, so the copy isn't made twice
            runCatching {
                val list = lists.get(id) ?: return@runCatching null
                val remote = list.remoteId?.takeIf { it.isNotEmpty() }
                    ?: youtube.createPlaylist(list.name)?.also { lists.setRemoteId(id, it); ops.attachRemoteId(id, it) }
                    ?: return@runCatching null
                if (youtube.addAll(remote, songs) && youtube.setPrivacy(remote, "UNLISTED")) "https://music.youtube.com/playlist?list=" + remote.removePrefix("VL") else null
            }.getOrNull()
        }
    }

    private suspend fun send() {
        for (op in ops.pending()) {
            val done = runCatching {
                when (op.op) {
                    "like" -> { youtube.setLiked(op.videoId, true); true }
                    "unlike" -> { youtube.setLiked(op.videoId, false); true }
                    "create_playlist" -> youtube.createPlaylist(op.title)?.also { lists.setRemoteId(op.playlistId, it); ops.attachRemoteId(op.playlistId, it) } != null
                    "add_to_playlist" -> op.remoteId.isNotEmpty() && youtube.addToPlaylist(op.remoteId, op.videoId)
                    "remove_from_playlist" -> op.remoteId.isNotEmpty() && youtube.removeFromPlaylist(op.remoteId, op.videoId)
                    "rename_playlist" -> op.remoteId.isNotEmpty() && youtube.renamePlaylist(op.remoteId, op.title)
                    "delete_playlist" -> youtube.deletePlaylist(op.remoteId)
                    else -> true // an operation this version doesn't know: skipped, not retried
                }
            }.getOrDefault(false)
            if (done) ops.remove(op.id) else ops.failed(op.id)
        }
        ops.dropExhausted(6)
    }
}

