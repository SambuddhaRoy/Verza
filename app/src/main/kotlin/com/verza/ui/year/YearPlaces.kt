package com.verza.ui.year

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.verza.data.artAt
import com.verza.data.year.Year
import com.verza.graph
import com.verza.ui.kit.takesTouches
import com.verza.ui.theme.LocalPalette
import com.verza.ui.theme.Type
import kotlinx.coroutines.launch

/**
 * Where Your year shows: asked about once on the first start of its season, a card on Home until it's
 * hidden there, a section of Library and a row of Settings (the desktop's year.js, yearBoot and the
 * rest). [peek] is the year to show, read when the app opens; null when there isn't enough of one.
 */
class YearUi {
    var peek by mutableStateOf<Year.Summary?>(null)
    var open by mutableStateOf(false)
}
val LocalYear = staticCompositionLocalOf { YearUi() }

private val Field = listOf(Color(0xFF2A0B5E), Color(0xFF7B2CFF), Color(0xFFFF3D8B), Color(0xFFFF8A00))
private val Cream = Color(0xFFFFF7EE)

/** The intro's colours as pools on a field, behind the card and the question. */
private fun Modifier.yearColours() = drawBehind {
    drawRect(Field[0])
    drawRect(Brush.radialGradient(listOf(Field[1], Field[1].copy(alpha = 0f)), center = Offset(size.width * 0.1f, size.height * 0.2f), radius = size.maxDimension * 0.6f))
    drawRect(Brush.radialGradient(listOf(Field[2], Field[2].copy(alpha = 0f)), center = Offset(size.width * 0.75f, 0f), radius = size.maxDimension * 0.5f))
    drawRect(Brush.radialGradient(listOf(Field[3], Field[3].copy(alpha = 0f)), center = Offset(size.width, size.height), radius = size.maxDimension * 0.55f))
}

/** Three of the year's covers, fanned out. */
@Composable
private fun Fan(top: List<Year.SongTotal>, side: Dp) = Box(Modifier.size(side * 2, side + 16.dp)) {
    top.take(3).forEachIndexed { i, t ->
        AsyncImage(t.art?.let { artAt(it, 240) }, null, contentScale = ContentScale.Crop,
            modifier = Modifier.offset(x = side / 2 * i, y = if (i == 1) 2.dp else 8.dp).size(side).rotate(listOf(-9f, 0f, 9f)[i])
                .clip(RoundedCornerShape(side / 8)).background(Color.Black.copy(alpha = 0.2f)))
    }
}

/** The year as a card: its name, a line, its covers, and the way in. Home's has a way to hide it. [side] is the room either side. */
@Composable
fun YearCard(onHide: (() -> Unit)? = null, side: Dp = 20.dp) {
    val ui = LocalYear.current
    val peek = ui.peek ?: return
    BoxWithConstraints(Modifier.padding(horizontal = side, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).yearColours().clickable { ui.open = true }) {
        val wide = maxWidth > 340.dp
        Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Your ${peek.year}", style = TextStyle(fontFamily = Faces.Display, fontWeight = FontWeight.Black, fontSize = 36.sp, lineHeight = 36.sp, color = Cream), maxLines = 1)
                Text("Your year in music is here.", style = TextStyle(fontFamily = Faces.Text, fontSize = 17.sp, lineHeight = 22.sp, color = Cream), modifier = Modifier.padding(top = 6.dp))
                Box(Modifier.padding(top = 14.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(Cream).clickable { ui.open = true }.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                    Text("See your year", style = TextStyle(fontFamily = Faces.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Field[0]))
                }
            }
            if (wide) Fan(peek.topSongs, 54.dp)
        }
        if (onHide != null) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(44.dp).clip(CircleShape).clickable(onClick = onHide).semantics { contentDescription = "Hide from Home" }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, null, tint = Cream, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Home's card, in the year's season, until it's hidden there; then a note says where it went. */
@Composable
fun YearHomeCard(onHidden: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val peek = LocalYear.current.peek ?: return
    val hidden by graph.settings.yearHidden.flow.collectAsState(initial = null)
    if (!Year.inSeason() || hidden == null || hidden == peek.year) return
    YearCard(onHide = { scope.launch { graph.settings.yearHidden.set(peek.year) }; onHidden() })
}

/** The question on the first start of the season: see it now, or later from Home. */
@Composable
fun YearAsk(onAnswer: (see: Boolean) -> Unit) {
    val peek = LocalYear.current.peek ?: return
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).takesTouches(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(24.dp).widthIn(max = 420.dp).clip(RoundedCornerShape(28.dp)).background(p.surfaceHigh)) {
            Box(Modifier.fillMaxWidth().height(190.dp).yearColours()) {
                Box(Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 18.dp)) { Fan(peek.topSongs, 72.dp) }
                Text("${peek.year}", style = TextStyle(fontFamily = Faces.Display, fontWeight = FontWeight.Black, fontSize = 78.sp, lineHeight = 72.sp, color = Cream),
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 16.dp))
            }
            Text("Your ${peek.year} is here", style = Type.Section, color = p.ink, modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 20.dp))
            Text("See your top songs, artists and genres, and how your year sounded.", style = Type.RowTitle, color = p.inkMuted, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                com.verza.ui.kit.Word("Not now") { onAnswer(false) }
                com.verza.ui.kit.Word("See your year", p.accent) { onAnswer(true) }
            }
        }
    }
}

/** Settings' row: the story, any time there's a year to show. */
@Composable
fun YearSettingsRow() {
    val ui = LocalYear.current
    val p = LocalPalette.current
    val year = ui.peek?.year ?: Year.shown()
    Row(Modifier.fillMaxWidth().clickable(enabled = ui.peek != null) { ui.open = true }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Your $year", style = Type.RowTitle, color = p.ink)
            Text(if (ui.peek != null) "Your top songs, artists and genres of the year, as a story." else "Listen to more music and your year shows up here.", style = Type.Small, color = p.inkMuted)
        }
        if (ui.peek != null) Text("Open", style = Type.RowTitle, color = p.accent)
    }
}

/** The way the story opens: a quick fade and a little growth, over everything. */
@Composable
fun YearOverlay() {
    val ui = LocalYear.current
    AnimatedVisibility(ui.open, enter = fadeIn(com.verza.ui.kit.enterTween()) + scaleIn(com.verza.ui.kit.settle(), initialScale = 0.96f), exit = fadeOut(com.verza.ui.kit.exitTween())) {
        YearStory(onClose = { ui.open = false })
    }
}
