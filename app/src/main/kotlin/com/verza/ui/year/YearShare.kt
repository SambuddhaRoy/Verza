package com.verza.ui.year

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.verza.Graph
import com.verza.R
import com.verza.data.Song
import com.verza.data.artAt
import com.verza.data.mixes.Taste
import com.verza.data.year.Year
import com.verza.graph
import com.verza.ui.kit.Word
import com.verza.ui.theme.LocalPalette
import com.verza.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * The year's playlists and its picture, as the desktop's year.js makes them (yearLists, yearPoster):
 * four playlists to play or keep, at the story's end and in Library, and the year on one picture the
 * size of a story, handed to the apps here that take a picture.
 */

internal class YearList(val key: String, val name: String, val about: String, val songs: List<Year.SongTotal>) {
    fun asSongs() = songs.map { Song(it.id, it.title, it.artist, art = it.art) }
}

private val PART_WORDS = mapOf(
    "late" to ("late nights" to "after 10 pm"), "morning" to ("mornings" to "before noon"),
    "afternoon" to ("afternoons" to "between noon and 5 pm"), "evening" to ("evenings" to "between 5 and 10 pm"),
)

/** The year's playlists: its top songs, and three more from its numbers, each when it has five songs or more. */
internal fun yearLists(d: Year.Summary): List<YearList> {
    val (part, span) = PART_WORDS[d.daypart] ?: PART_WORDS.getValue("evening")
    return listOf(
        YearList("top", "Your top songs ${d.year}", "The songs you played most this year.", d.topSongs),
        YearList("months", "Your ${d.year}, month by month", "Three songs from each month, in the order you lived them.", d.lists.months),
        YearList("part", "Your $part ${d.year}", "The songs you played most $span.", d.lists.part),
        YearList("artists", "Your top artists ${d.year}", "The best of your five favourite artists, one after another.", d.lists.artists),
    ).filter { it.songs.size >= if (it.key == "top") 1 else 5 }
}

/** One of the year's playlists, kept; saved again, the same one is brought up to date. */
internal suspend fun saveList(graph: Graph, l: YearList): String {
    val library = graph.library
    val id = library.playlistNamed(l.name) ?: library.createPlaylist(l.name)
    val have = library.songIdsIn(id)
    for (t in l.songs) if (t.id !in have) library.addToPlaylist(id, Song(t.id, t.title, t.artist, art = t.art))
    runCatching { graph.sync.flush() }
    return "Saved to your playlists as ${l.name}"
}

// ── the picture ─────────────────────────────────────────────────────────────

private const val SITE = "https://sambuddharoy.github.io/Verza-Next-releases/"

/** What goes with the picture where an app takes words too. */
internal fun shareText(d: Year.Summary) =
    "My ${d.year} in music: ${num(d.minutes)} minutes" + (d.topArtists.firstOrNull()?.let { ", with ${it.name} on top" } ?: "") + ". $SITE"

/**
 * The year on one picture the size of a story (1080 x 1920), the desktop's yearPoster: the last slide's
 * colours seen through the fluted glass (each flute a wider strip of them squeezed in, shaded from its
 * left edge to its right), the top artist's face, the top five artists and songs, the minutes and the genre.
 */
internal suspend fun yearPoster(context: Context, s: Year.Story): Bitmap {
    val d = s.sum
    val a = d.topArtists.firstOrNull()
    var face: Bitmap? = null
    for (u in listOfNotNull(a?.let { s.pictures[it.name.lowercase()] }, d.topSongs.firstOrNull()?.art, a?.art)) {
        face = runCatching {
            SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(artAt(u, 720)).allowHardware(false).build()).image?.toBitmap()
        }.getOrNull()
        if (face != null) break
    }
    return withContext(Dispatchers.Default) { drawPoster(context, s, face) }
}

private fun drawPoster(context: Context, s: Year.Story, face: Bitmap?): Bitmap {
    val d = s.sum
    val w = 1080
    val h = 1920
    val pad = 88f
    val c = YC.getValue("summary")
    val field = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(field).apply {
        drawColor(c.g[0].toArgb())
        listOf(Triple(0.15f, 0.16f, 0.62f), Triple(0.9f, 0.46f, 0.58f), Triple(0.3f, 0.92f, 0.66f)).forEachIndexed { i, (px, py, r) ->
            val col = c.g[i + 1].toArgb()
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = RadialGradient(px * w, py * h, r * h, col, col and 0x00FFFFFF, Shader.TileMode.CLAMP) })
        }
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val x = Canvas(out)
    val flute = 60
    val take = (flute * 1.8f).roundToInt()
    val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    for (fx in 0 until w step flute) {
        val sx = (fx - flute * 0.4f).roundToInt().coerceIn(0, w - take)
        val to = RectF(fx.toFloat(), 0f, (fx + flute).toFloat(), h.toFloat())
        x.drawBitmap(field, Rect(sx, 0, sx + take, h), to, smooth)
        x.drawRect(to, Paint().apply {
            shader = LinearGradient(to.left, 0f, to.right, 0f, intArrayOf(0x1FFFFFFF, 0x00FFFFFF, 0x00000000, 0x33000000), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        })
    }
    field.recycle()

    val side = 620f
    val frame = RectF((w - side) / 2, 340f, (w + side) / 2, 340f + side)
    x.drawRoundRect(frame, 44f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.g[1].toArgb(); setShadowLayer(80f, 0f, 30f, 0x66000000) })
    if (face != null) {
        val k = minOf(face.width, face.height)
        val l = (face.width - k) / 2
        val t = (face.height - k) / 2
        x.save()
        x.clipPath(Path().apply { addRoundRect(frame, 44f, 44f, Path.Direction.CW) })
        x.drawBitmap(face, Rect(l, t, l + k, t + k), frame, smooth)
        x.restore()
    }

    val sprat = ResourcesCompat.getFont(context, R.font.sprat_condensed_black)
    val apfel = ResourcesCompat.getFont(context, R.font.apfel_grotezk)
    val fett = ResourcesCompat.getFont(context, R.font.apfel_grotezk_fett)
    fun paint(face: Typeface?, size: Float, color: Int = android.graphics.Color.WHITE, alpha: Float = 1f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face; textSize = size; this.color = color; this.alpha = (alpha * 255).roundToInt()
        setShadowLayer(24f, 0f, 4f, 0x47000000)
    }
    /** The largest size from [from] down to [to] at which [text] fits [room]. */
    fun sizeFor(text: String, face: Typeface?, from: Float, to: Float, room: Float): Float {
        val p = Paint().apply { typeface = face }
        var size = from
        while (size > to) { p.textSize = size; if (p.measureText(text) <= room) break; size -= 4f }
        return size
    }
    fun cut(text: String, p: Paint, room: Float): String {
        if (p.measureText(text) <= room) return text
        var t = text
        while (t.length > 1 && p.measureText("$t…") > room) t = t.dropLast(1)
        return t.trimEnd() + "…"
    }

    x.drawText("VERZA", pad, 120f, paint(fett, 30f).apply { letterSpacing = 0.23f })
    val head = "Your ${d.year}"
    x.drawText(head, pad, 282f, paint(sprat, sizeFor(head, sprat, 170f, 90f, w - 2 * pad)))

    val colW = (w - 2 * pad - 56f) / 2
    val cols = floatArrayOf(pad, pad + colW + 56f)
    listOf("Top artists" to d.topArtists.take(5).map { it.name }, "Top songs" to d.topSongs.take(5).map { it.title }).forEachIndexed { k, (label, names) ->
        x.drawText(label, cols[k], 1076f, paint(fett, 32f, alpha = 0.82f))
        // One size for the column, small enough for most of its names to fit whole; the rest are cut.
        val size = maxOf(36f, names.minOfOrNull { sizeFor(it, sprat, 50f, 36f, colW - 46f) } ?: 50f)
        names.forEachIndexed { i, n ->
            val y = 1150f + i * 68f
            x.drawText("${i + 1}", cols[k], y, paint(fett, 30f, alpha = 0.66f))
            val np = paint(sprat, size)
            x.drawText(cut(n, np, colW - 46f), cols[k] + 46f, y, np)
        }
    }
    val type = TYPES[s.type] ?: TYPES.getValue("allrounder")
    val stats = listOf("Minutes listened" to num(d.minutes), s.genres?.let { "Top genre" to Taste.displayName(it.genre) } ?: ("Listening type" to type.first))
    stats.forEachIndexed { k, (label, value) ->
        x.drawText(label, cols[k], 1546f, paint(fett, 32f, alpha = 0.82f))
        val vp = paint(sprat, sizeFor(value, sprat, 120f, 56f, colW), if (k == 0) c.accent.toArgb() else android.graphics.Color.WHITE)
        x.drawText(cut(value, vp, colW), cols[k], 1664f, vp)
    }
    x.drawText("Your year in music, on Verza", pad, 1836f, paint(apfel, 30f, alpha = 0.82f))
    return out
}

/** The picture in the cache, where the share provider hands it out. */
private fun posterFile(context: Context, b: Bitmap, year: Int): Uri {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, "your-$year-in-music.png")
    file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return FileProvider.getUriForFile(context, "${context.packageName}.share", file)
}

/** The picture in Pictures/Verza, for posting later. Android 10 and up, where it needs no permission. */
private fun saveToPictures(context: Context, b: Bitmap, year: Int): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "Your $year in music.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Verza")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    context.contentResolver.openOutputStream(uri)?.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return false
    true
}.getOrDefault(false)

// ── where it goes ───────────────────────────────────────────────────────────

/** The apps a year is most often posted to, in that order, offered when they're here. */
private val APPS = listOf(
    "Instagram" to "com.instagram.android", "WhatsApp" to "com.whatsapp", "X" to "com.twitter.android",
    "Snapchat" to "com.snapchat.android", "Facebook" to "com.facebook.katana", "Threads" to "com.instagram.barcelona",
    "Telegram" to "org.telegram.messenger", "Messenger" to "com.facebook.orca", "TikTok" to "com.zhiliaoapp.musically",
    "Reddit" to "com.reddit.frontpage", "Discord" to "com.discord", "Bluesky" to "xyz.blueskyweb.app",
)
private class App(val name: String, val pkg: String, val icon: ImageBitmap)

private fun appsHere(context: Context): List<App> {
    val pm = context.packageManager
    val here = runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("image/png"), 0).map { it.activityInfo.packageName }.toSet() }.getOrDefault(emptySet())
    return APPS.filter { it.second in here }.mapNotNull { (name, pkg) -> runCatching { App(name, pkg, pm.getApplicationIcon(pkg).toBitmap(144, 144).asImageBitmap()) }.getOrNull() }
}

/** The picture to [pkg], or to the phone's own share sheet when null. */
private fun send(context: Context, uri: Uri, text: String, pkg: String?) {
    val send = Intent(Intent.ACTION_SEND).setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, text)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    val intent = if (pkg != null) send.setPackage(pkg) else Intent.createChooser(send, "Share your year")
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * The share sheet: the picture as it will look, the apps here that take it, and keys to save it or pick
 * another way. [story] when it's to hand (the story's end); from Library it's read again, from the cache.
 */
@Composable
internal fun ShareSheet(year: Int, story: Year.Story?, onClose: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    val made by produceState<Triple<Bitmap, Uri, Year.Story>?>(null, story) {
        val s = story ?: graph.year.story(year, 0) ?: return@produceState
        val b = yearPoster(context, s)
        value = Triple(b, withContext(Dispatchers.IO) { posterFile(context, b, s.sum.year) }, s)
    }
    val apps = remember { appsHere(context) }
    // A card in the middle of the screen, as the app's other questions are; it scrolls on a short screen.
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(p.surfaceHigh).verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("Share your year", style = Type.Section, color = p.ink)
            Box(Modifier.padding(vertical = 14.dp).height(290.dp).aspectRatio(9f / 16f).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(YC.getValue("summary").g))) {
                made?.let { Image(it.first.asImageBitmap(), "Your year in music, as a picture", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val ready = made
                for (a in apps) Target(a.name, "Share to ${a.name}", ready != null, { Image(a.icon, null, Modifier.size(52.dp).clip(CircleShape)) }) { ready?.let { send(context, it.second, shareText(it.third.sum), a.pkg) } }
                if (Build.VERSION.SDK_INT >= 29) Target("Save", "Save the picture", ready != null, { Glyph(Icons.Rounded.Download) }) {
                    ready?.let { m -> scope.launch { note = if (withContext(Dispatchers.IO) { saveToPictures(context, m.first, m.third.sum.year) }) "Saved to Pictures" else "Couldn't save the picture" } }
                }
                Target("More", "More ways to share", ready != null, { Glyph(Icons.Rounded.MoreHoriz) }) { ready?.let { send(context, it.second, shareText(it.third.sum), null) } }
            }
            note?.let { Text(it, style = Type.Small, color = p.inkMuted, modifier = Modifier.padding(top = 8.dp)) }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) { Word("Done", onClick = onClose) }
        }
    }
}

@Composable
private fun Glyph(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val p = LocalPalette.current
    Box(Modifier.size(52.dp).clip(CircleShape).background(p.fill), contentAlignment = Alignment.Center) { Icon(icon, null, tint = p.ink, modifier = Modifier.size(24.dp)) }
}

/** An app to share to, or another way: its icon over its name. */
@Composable
private fun Target(name: String, label: String, enabled: Boolean, icon: @Composable () -> Unit, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.width(72.dp).clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp).semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { icon() }
        Text(name, style = Type.Small, color = if (enabled) p.ink else p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}
