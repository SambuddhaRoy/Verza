package com.verza

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.verza.data.SharedSession
import com.verza.data.Sessions
import com.verza.data.toSong
import com.verza.data.videoIdIn
import com.verza.ui.Shell
import com.verza.ui.theme.VerzaTheme
import com.verza.ui.theme.coverSwatches
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A "listen along" link waiting for a yes. */
    private var incoming by mutableStateOf<SharedSession?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Only on a fresh start: after a rotation the launching intent is still here, and taking it
        // again would restart a shared song mid-listen.
        if (savedInstanceState == null) take(intent)
        // What the first frame needs, read before it: read as they came, the app drew nothing until the
        // font was known, then drew itself in magenta, then again in the last cover's colours.
        val settings = graph.settings
        val (font0, design0, swatches0) = kotlinx.coroutines.runBlocking { Triple(settings.font.get(), settings.design.get(), settings.lastSwatches.get()) }
        val kept = swatches0.split(',').mapNotNull { it.toIntOrNull()?.let(::Color) }
        setContent {
            // After the first frame: connecting starts the player's service on the main thread, and
            // done first it held the first frame back. Then any likes still to send to the account, and a look for an update.
            // The phone's music is read so a song it has plays from its file, wherever it's queued from.
            LaunchedEffect(Unit) {
                withFrameNanos { }
                graph.player.connect()
                if (graph.phone.allowed()) graph.scope.launch { runCatching { graph.phone.scan() } }
                // 3D covers are on from the start: their model comes down by itself, once, off mobile data.
                if (android.os.Build.VERSION.SDK_INT >= 33 && graph.settings.deepCovers.flow.first()) graph.scope.launch { graph.deep.fetchUnmetered() }
                graph.downloads.sortEarlier()
                graph.sync.flush(); graph.updates.check()
            }
            val playing by graph.player.state.collectAsState()
            val design by settings.design.flow.collectAsState(initial = design0)
            val swatches = coverSwatches(playing.song?.art, kept)
            LaunchedEffect(swatches) { if (swatches.isNotEmpty() && swatches != kept) settings.lastSwatches.set(swatches.joinToString(",") { it.toArgb().toString() }) }
            VerzaTheme(swatches = swatches, look = com.verza.ui.look.lookFor(design), font = font0) {
                Shell()
                incoming?.let { ListenAlong(it) }
            }
        }
        // Compose paints every pixel; the window's own colour under it was one more full-screen fill a frame.
        window.setBackgroundDrawable(null)
    }

    // Computers with Verza Connect are watched while the app is on screen, and not a moment longer.
    override fun onStart() { super.onStart(); graph.connect.start() }
    override fun onStop() { graph.connect.stop(); super.onStop() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /** A link opened or text shared into the app. */
    private fun take(intent: Intent?) {
        val data = intent?.data
        if (intent?.action == Intent.ACTION_VIEW && data?.scheme == "verza") {
            incoming = Sessions.read(data.toString())
            if (incoming == null) Toast.makeText(this, "That listening session link doesn't work", Toast.LENGTH_SHORT).show()
            return
        }
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        val id = videoIdIn(text)
        if (id != null) graph.player.playId(id)
        else Toast.makeText(this, "No YouTube link in that to play", Toast.LENGTH_SHORT).show()
    }

    // Asked, never started on its own: anyone can make one of these links.
    @androidx.compose.runtime.Composable
    private fun ListenAlong(session: SharedSession) {
        val n = session.tracks.size
        val first = session.tracks[session.index].title
        AlertDialog(
            onDismissRequest = { incoming = null },
            title = { Text("Listen along?") },
            text = { Text("Someone shared $n ${if (n == 1) "song" else "songs"}${if (first.isNotBlank()) ", playing \"$first\"" else ""}. This replaces your queue.") },
            confirmButton = {
                TextButton(onClick = {
                    graph.player.play(session.tracks.map { it.toSong() }, session.index, session.positionMs)
                    incoming = null
                }) { Text("Listen") }
            },
            dismissButton = { TextButton(onClick = { incoming = null }) { Text("Not now") } },
        )
    }
}
