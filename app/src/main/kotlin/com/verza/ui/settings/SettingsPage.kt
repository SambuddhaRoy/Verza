package com.verza.ui.settings

import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import com.verza.ui.kit.Masthead
import com.verza.ui.kit.Hairline
import com.verza.ui.kit.Group
import com.verza.ui.kit.Glassed
import com.verza.ui.kit.ChromeButton
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import com.verza.ui.kit.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.verza.BuildConfig
import com.verza.data.Setting
import com.verza.data.sources.SourceProblem
import com.verza.data.youtube.Quality
import com.verza.graph
import com.verza.ui.kit.LocalDockHeight
import com.verza.ui.kit.SectionTitle
import com.verza.ui.theme.Corner
import com.verza.ui.theme.LocalPalette
import com.verza.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings' sections. The first page is a short list of them; each opens on its own page. */
private enum class Part(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Playback("Playback", Icons.Rounded.PlayCircleOutline),
    Downloads("Downloads", Icons.Rounded.Download),
    Sources("Lossless sources", Icons.Rounded.GraphicEq),
    Devices("Devices", Icons.Rounded.Devices),
    Elsewhere("Listening elsewhere", Icons.Rounded.Public),
    Library("Your library", Icons.Rounded.LibraryMusic),
}

@Composable
fun SettingsPage(onBack: () -> Unit, onSignIn: () -> Unit, onEqualizer: () -> Unit) {
    val graph = LocalContext.current.graph
    val s = graph.settings
    val scope = rememberCoroutineScope()
    var part by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Part?>(null) }
    var adding by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(part != null) { part = null }

    Glassed(
        ground = androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.fillMaxSize(),
        content = {
            // A section comes in from the right over the list, and goes back out that way.
            androidx.compose.animation.AnimatedContent(
                part, label = "part",
                transitionSpec = {
                    val into = targetState != null
                    (androidx.compose.animation.slideInHorizontally(com.verza.ui.kit.settle()) { w -> if (into) w / 6 else -w / 6 } + androidx.compose.animation.fadeIn(com.verza.ui.kit.enterTween())) togetherWith
                        androidx.compose.animation.fadeOut(com.verza.ui.kit.exitTween())
                },
            ) { shown ->
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 52.dp, bottom = 24.dp + LocalDockHeight.current)) {
                    item { Masthead(shown?.title ?: "Settings") }
                    when (shown) {
                        null -> item { Overview(onSignIn, onOpen = { part = it }) }
                        Part.Playback -> item {
                            val quality by s.quality.flow.collectAsState(initial = Quality.HIGH.name)
                            val fade by s.fadeSeconds.flow.collectAsState(initial = 0)
                            Group(null, Modifier.padding(horizontal = 16.dp)) {
                                Choice("Audio quality", null, listOf("HIGH" to "Best", "MEDIUM" to "Medium", "LOW" to "Data saver"), quality) { scope.launch { s.quality.set(it) } }
                                Hairline()
                                Toggle("Resume on open", null, s.resumeOnOpen)
                                Hairline()
                                NavRow(null, "Equaliser", null, onClick = onEqualizer)
                            }
                            Group("Between songs", Modifier.padding(horizontal = 16.dp)) {
                                Choice("Fade", "Blend each song into the next", listOf(0 to "Off", 3 to "3s", 6 to "6s", 12 to "12s"), fade) { scope.launch { s.fadeSeconds.set(it) } }
                                Hairline()
                                Toggle("No silence", "Go straight from one song into the next", s.skipSilence)
                                Hairline()
                                Toggle("Mix like a DJ", "Mix songs on the beat, with echoes, rolls and cuts", s.mixDj)
                            }
                            if (android.os.Build.VERSION.SDK_INT >= 33) Group(null, Modifier.padding(horizontal = 16.dp)) { DeepCovers() }
                        }
                        Part.Downloads -> item {
                            Group(null, Modifier.padding(horizontal = 16.dp)) { Lossless() }
                            Group(null, Modifier.padding(horizontal = 16.dp)) { SaveTo() }
                        }
                        Part.Sources -> item { Sources(onAdd = { adding = true }) }
                        Part.Devices -> item {
                            Group(null, Modifier.padding(horizontal = 16.dp), footer = "Your playlists and likes stay in sync with your computers. Nothing is ever deleted.") {
                                com.verza.ui.kit.Devices()
                            }
                            Group("Flick", Modifier.padding(horizontal = 16.dp)) {
                                Toggle("Flick to move music", "Flick toward your computer to play there, and back to bring it home", s.flick)
                                Hairline()
                                Toggle("Ask which to keep", "When something's already playing", s.flickAsk)
                            }
                        }
                        Part.Elsewhere -> item {
                            Group("ListenBrainz", Modifier.padding(horizontal = 16.dp), footer = "Its weekly mixes go on Home. Connect Spotify to ListenBrainz to bring your Spotify listening too.") { ListenBrainz() }
                            Group("Spotify mixes", Modifier.padding(horizontal = 16.dp), footer = "Paste a link to any Spotify playlist, like Discover Weekly. It stays up to date on Home. No account needed.") { SpotifyFollow() }
                        }
                        Part.Library -> item {
                            Group(null, Modifier.padding(horizontal = 16.dp)) { com.verza.ui.year.YearSettingsRow() }
                            Group(null, Modifier.padding(horizontal = 16.dp)) { LibraryFile() }
                            Group("Random", Modifier.padding(horizontal = 16.dp)) {
                                val langs by s.randomLangs.flow.collectAsState(initial = listOf("English"))
                                var choosing by remember { mutableStateOf(false) }
                                NavRow(null, "Languages", com.verza.ui.random.langsLabel(langs)) { choosing = true }
                                if (choosing) com.verza.ui.random.Languages(onDone = { choosing = false })
                            }
                            Group("Search", Modifier.padding(horizontal = 16.dp)) {
                                Toggle("Save search history", null, s.saveSearchHistory)
                                Hairline()
                                Action("Clear search history", null, accent = true) { scope.launch { s.searchHistory.set(emptyList()) } }
                            }
                        }
                    }
                }
            }
        },
        glass = {
            com.verza.ui.kit.TopScrim()
            ChromeButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { if (part != null) part = null else onBack() }
        },
    )
    if (adding) AddSource(onDone = { adding = false })
}

/** The first page: the account, a row per section with what it's set to, the font, and About. */
@Composable
private fun Overview(onSignIn: () -> Unit, onOpen: (Part) -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val s = graph.settings
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val cookie by graph.account.cookie.collectAsState()
    val quality by s.quality.flow.collectAsState(initial = Quality.HIGH.name)
    val lossless by s.losslessDownloads.flow.collectAsState(initial = false)
    val sources by graph.sourceList.collectAsState()
    val paired by graph.connect.paired.flow.collectAsState(initial = emptyList())
    val lb by graph.mixPrefs.listenBrainzUser.flow.collectAsState(initial = "")
    val spotify by graph.mixPrefs.spotifyLinks.flow.collectAsState(initial = "")
    Column {
        Group(null, Modifier.padding(horizontal = 16.dp)) {
            if (cookie.isNullOrBlank()) NavRow(Icons.Rounded.AccountCircle, "Sign in to YouTube Music", null, accent = true, onClick = onSignIn)
            else Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AccountCircle, null, tint = p.ink, modifier = Modifier.size(22.dp))
                Text("YouTube Music", style = Type.RowTitle, color = p.ink, modifier = Modifier.weight(1f).padding(start = 14.dp))
                com.verza.ui.kit.SmallWord("Sign out", p.accent) { scope.launch { graph.account.set(null) } }
            }
        }
        Group(null, Modifier.padding(horizontal = 16.dp)) {
            val q = mapOf("HIGH" to "Best", "MEDIUM" to "Medium", "LOW" to "Data saver")[quality]
            NavRow(Part.Playback.icon, Part.Playback.title, q) { onOpen(Part.Playback) }
            Hairline(36.dp)
            NavRow(Part.Downloads.icon, Part.Downloads.title, if (lossless) "Lossless" else "Regular") { onOpen(Part.Downloads) }
            Hairline(36.dp)
            NavRow(Part.Sources.icon, Part.Sources.title, if (sources.isEmpty()) "None" else "${sources.size}") { onOpen(Part.Sources) }
            Hairline(36.dp)
            NavRow(Part.Devices.icon, Part.Devices.title, paired.size.takeIf { it > 0 }?.let { if (it == 1) paired[0].name else "$it computers" }) { onOpen(Part.Devices) }
        }
        Group(null, Modifier.padding(horizontal = 16.dp)) {
            DesignRow()
            Hairline(36.dp)
            FontRow()
            Hairline(36.dp)
            NavRow(Part.Library.icon, Part.Library.title, null) { onOpen(Part.Library) }
            Hairline(36.dp)
            val on = listOfNotNull("ListenBrainz".takeIf { lb.isNotBlank() }, "Spotify".takeIf { spotify.isNotBlank() })
            NavRow(Part.Elsewhere.icon, Part.Elsewhere.title, on.joinToString(", ").ifEmpty { null }) { onOpen(Part.Elsewhere) }
        }
        Group(null, Modifier.padding(horizontal = 16.dp)) {
            val ready by graph.updates.ready.collectAsState()
            var checked by remember { mutableStateOf<String?>(null) }
            NavRow(Icons.Rounded.SystemUpdate, if (ready != null) "Update to ${ready!!.version}" else "Check for updates", checked ?: BuildConfig.VERSION_NAME, accent = ready != null, chevron = false) {
                val r = ready
                if (r != null) com.verza.ui.home.install(context, r)
                else { checked = "Looking…"; scope.launch { checked = graph.updates.check()?.let { "${it.version} is downloading" } ?: "Up to date" } }
            }
            Hairline(36.dp)
            val links = androidx.compose.ui.platform.LocalUriHandler.current
            NavRow(Icons.Rounded.StarOutline, "Star Verza on GitHub", null, chevron = false) { links.openUri("https://github.com/SambuddhaRoy/Verza") }
        }
    }
}

/** A row that opens something: a symbol, its name, what it's set to, and a chevron. */
@Composable
private fun NavRow(icon: androidx.compose.ui.graphics.vector.ImageVector?, title: String, value: String?, accent: Boolean = false, chevron: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = if (accent) p.accent else p.ink, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(14.dp)) }
        Text(title, style = Type.RowTitle, color = if (accent) p.accent else p.ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (value != null) Text(value, style = Type.RowSubtitle, color = p.inkMuted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).widthIn(max = 160.dp))
        if (chevron) Icon(Icons.Rounded.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.padding(start = 4.dp).size(20.dp))
    }
}

/** A row that does something when pressed: its name, and a line under it if it needs one. */
@Composable
private fun Action(title: String, subtitle: String?, accent: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text(title, style = Type.RowTitle, color = if (accent) p.accent else p.ink)
            if (subtitle != null) Text(subtitle, style = Type.Small, color = p.inkMuted)
        }
    }
}

/** Your own music servers: when one has the song, it plays in lossless. Only a link's host is shown. */
@Composable
private fun Sources(onAdd: () -> Unit) {
    val graph = LocalContext.current.graph
    val s = graph.settings
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val sources by graph.sourceList.collectAsState()
    Group(null, Modifier.padding(horizontal = 16.dp), footer = "Add your own music server. When it has the song, you hear it in lossless.") {
        for ((i, source) in sources.withIndex()) {
            // Only the host: the rest of a link can be a password.
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(source.name, style = Type.RowTitle, color = p.ink)
                    Text(runCatching { java.net.URI(source.url).host }.getOrNull().orEmpty(), style = Type.Small, color = p.inkMuted)
                }
                com.verza.ui.kit.SmallWord("remove", p.accent, "Remove ${source.name}") { scope.launch { s.sources.set(sources.filterIndexed { j, _ -> j != i }) } }
            }
            Hairline()
        }
        Action("Add a source", null, accent = true, onClick = onAdd)
        if (sources.isNotEmpty()) {
            Hairline()
            Toggle("Use on mobile data", "A lossless song uses about 30 MB", s.sourcesOnMobileData)
        }
    }
}

/** Paste a link; it's checked against the server before it's kept. */
@Composable
private fun AddSource(onDone: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Add a source") },
        text = {
            Column {
                com.verza.ui.kit.Field(link, { link = it; problem = null }, placeholder = "https://…/manifest.json",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                problem?.let { Text(it, style = Type.RowSubtitle, color = androidx.compose.ui.graphics.Color(0xFFE5484D), modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton(enabled = link.isNotBlank() && !checking, onClick = {
                checking = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { graph.sources.inspect(link) } }
                    checking = false
                    result.onSuccess { source ->
                        val list = graph.settings.sources.get()
                        if (list.none { it.url == source.url }) graph.settings.sources.set(list + source)
                        onDone()
                    }.onFailure { problem = (it as? SourceProblem)?.message ?: "Couldn't add that source." }
                }
            }) { Text(if (checking) "Checking…" else "Add") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

/**
 * 3D covers (data/deep/Deep.kt), on from the start. Turning it on fetches the depth model at once, on
 * any network, in the app's scope so leaving Settings doesn't stop it; the row says how far along it is.
 * Off deletes the model, stopping a download under way.
 */
@Composable
private fun DeepCovers() {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val on by graph.settings.deepCovers.flow.collectAsState(initial = false)
    val model by graph.deep.model.collectAsState()
    val note = when (val m = model) {
        is com.verza.data.deep.Deep.Model.Fetching -> "Downloading 3D covers, ${(m.share * 100).toInt()}%"
        com.verza.data.deep.Deep.Model.Failed -> if (on) "3D covers didn't download. Turn this off and on to try again." else null
        // On from the start, it waits for Wi-Fi; turned on here, it downloads at once.
        com.verza.data.deep.Deep.Model.Missing -> if (on) "Downloads on Wi-Fi (28 MB). Turn this off and on to get it now." else null
        else -> null
    } ?: "Covers move as you tilt your phone. A 28 MB download."
    Row(
        Modifier.fillMaxWidth().clickable {
            scope.launch {
                val next = !on
                graph.settings.deepCovers.set(next)
                if (next) graph.scope.launch { graph.deep.fetch() } else graph.deep.forget()
            }
        }.semantics(mergeDescendants = true) { role = Role.Switch; stateDescription = if (on) "On" else "Off" }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("3D covers", style = Type.RowTitle, color = LocalPalette.current.ink)
            Text(note, style = Type.Small, color = LocalPalette.current.inkMuted)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** A setting with a switch; the whole row toggles it, and says so to TalkBack. */
@Composable
private fun Toggle(title: String, subtitle: String?, setting: Setting<Boolean>) {
    val scope = rememberCoroutineScope()
    val on by setting.flow.collectAsState(initial = false)
    Row(
        Modifier.fillMaxWidth().clickable { scope.launch { setting.set(!on) } }
            .semantics(mergeDescendants = true) { role = Role.Switch; stateDescription = if (on) "On" else "Off" }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = Type.RowTitle, color = LocalPalette.current.ink)
            if (subtitle != null) Text(subtitle, style = Type.Small, color = LocalPalette.current.inkMuted)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** Glass or Expressive; a tap moves to the next. */
@Composable
private fun DesignRow() {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val current = com.verza.ui.look.LocalLook.current
    val looks = com.verza.ui.look.LOOKS
    val next = looks[(looks.indexOf(current) + 1) % looks.size]
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { scope.launch { graph.settings.design.set(next.id) } }
            .semantics(mergeDescendants = true) { stateDescription = current.name },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Palette, null, tint = p.ink, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 12.dp)) {
            Text("Design", style = Type.RowTitle, color = p.ink)
            Text(current.note, style = Type.Small, color = p.inkMuted)
        }
        Text(current.name, style = Type.RowSubtitle, color = p.accent)
    }
}

/**
 * The face: the phone's own (the default), Inter, the system's serif, mono or condensed, or any font
 * file the listener picks. Each choice in the menu is set in itself.
 */
@Composable
private fun FontRow() {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val choice by graph.settings.font.flow.collectAsState(initial = "system")
    var open by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val chosen = withContext(Dispatchers.IO) { com.verza.ui.look.Fonts.import(context, uri) }
            if (chosen == null) note = "That file isn't a font Verza can use"
            else { note = null; graph.settings.font.set(chosen); withContext(Dispatchers.IO) { com.verza.ui.look.Fonts.forgetOthers(context, chosen) } }
        }
    }
    androidx.compose.foundation.layout.Box {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { open = true }, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.TextFields, null, tint = p.ink, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 12.dp)) {
                Text("Font", style = Type.RowTitle, color = p.ink)
                note?.let { Text(it, style = Type.Small, color = p.inkMuted) }
            }
            Text(if (choice == "system" && com.verza.ui.look.LocalLook.current.ownFaces) "The design's own" else com.verza.ui.look.Fonts.label(choice), style = Type.RowSubtitle, color = p.inkMuted)
            Icon(Icons.Rounded.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.padding(start = 4.dp).size(20.dp))
        }
        androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
            for ((value, label) in com.verza.ui.look.Fonts.CHOICES) androidx.compose.material3.DropdownMenuItem(
                text = { Text(label, fontFamily = remember(value) { com.verza.ui.look.Fonts.face(value, context).second }, color = if (value == choice) p.accent else p.ink) },
                onClick = { open = false; scope.launch { graph.settings.font.set(value) } },
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(if (choice.startsWith("file:")) "${com.verza.ui.look.Fonts.label(choice)}, or another file" else "From a file", color = if (choice.startsWith("file:")) p.accent else p.ink) },
                onClick = { open = false; pick.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/vnd.ms-opentype", "application/octet-stream")) },
            )
        }
    }
}

/** A setting with a few values; a tap moves to the next. */
@Composable
private fun <T> Choice(title: String, subtitle: String?, options: List<Pair<T, String>>, value: T, onPick: (T) -> Unit) {
    val i = options.indexOfFirst { it.first == value }.coerceAtLeast(0)
    Row(
        Modifier.fillMaxWidth().clickable { onPick(options[(i + 1) % options.size].first) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = Type.RowTitle, color = LocalPalette.current.ink)
            if (subtitle != null) Text(subtitle, style = Type.Small, color = LocalPalette.current.inkMuted)
        }
        Text(options[i].second, style = Type.RowTitle, color = LocalPalette.current.accent)
    }
}

/**
 * A ListenBrainz username adds its weekly mixes to Home. Spotify listening reaches Verza this way:
 * connect Spotify to ListenBrainz there. Checked before it's kept, and the mixes build in the background.
 */
@Composable
private fun ListenBrainz() {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val user by graph.mixPrefs.listenBrainzUser.flow.collectAsState(initial = "")
    var typed by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    val p = LocalPalette.current
    if (user.isNotBlank()) Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("ListenBrainz: $user", style = Type.RowTitle, color = p.ink)
            Text("Its weekly mixes are on Home", style = Type.RowSubtitle, color = p.inkMuted)
        }
        TextButton(onClick = { scope.launch { graph.mixPrefs.listenBrainzUser.set(""); graph.mixes.rebuildListenBrainz() } }) { Text("Disconnect") }
    } else Column(Modifier.padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.verza.ui.kit.Field(typed, { typed = it; note = null }, placeholder = "Username", modifier = Modifier.weight(1f))
            TextButton(enabled = typed.isNotBlank(), onClick = {
                note = "Checking…"
                scope.launch {
                    note = when (val c = graph.listenBrainz.check(typed.trim())) {
                        is com.verza.data.mixes.ListenBrainzRepository.Check.Found -> { graph.mixPrefs.listenBrainzUser.set(typed.trim()); graph.mixes.rebuildListenBrainz(); null }
                        com.verza.data.mixes.ListenBrainzRepository.Check.NoSuchUser -> "There's no ListenBrainz user by that name"
                        com.verza.data.mixes.ListenBrainzRepository.Check.Unreachable -> "Couldn't reach ListenBrainz. Try again."
                    }
                }
            }) { Text("Connect") }
        }
        note?.let { Text(it, style = Type.RowSubtitle, color = p.inkMuted) }
    }
}

/**
 * Spotify's picks for you on Home: a link to Discover Weekly, Release Radar, a Daily Mix or any
 * playlist is followed, refreshed twice a day and played from YouTube Music (data/mixes/SpotifyMixes.kt).
 * Read once before it's kept, so a link that isn't a playlist says so here.
 */
@Composable
private fun SpotifyFollow() {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val raw by graph.mixPrefs.spotifyLinks.flow.collectAsState(initial = "")
    val ids = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val built by graph.mixes.spotifyMixes.collectAsState()
    var typed by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    Column(Modifier.padding(vertical = 8.dp)) {
        for (id in ids) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val mix = built.firstOrNull { it.id == "sp_$id" }
            Column(Modifier.weight(1f)) {
                Text(mix?.title ?: "Getting it ready…", style = Type.RowTitle, color = p.ink, maxLines = 1)
                if (mix != null) Text("${mix.items.size} songs on Home", style = Type.RowSubtitle, color = p.inkMuted)
            }
            TextButton(onClick = {
                scope.launch { graph.mixPrefs.spotifyLinks.set((ids - id).joinToString("\n")); graph.mixes.rebuildSpotify() }
            }) { Text("Remove") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.verza.ui.kit.Field(typed, { typed = it; note = null }, placeholder = "open.spotify.com/playlist/…", modifier = Modifier.weight(1f))
            TextButton(enabled = typed.isNotBlank(), onClick = {
                val id = com.verza.data.mixes.SpotifyMixes.idOf(typed)
                if (id == null) { note = "That isn't a link to a Spotify playlist"; return@TextButton }
                if (id in ids) { note = "That one's already on Home"; typed = ""; return@TextButton }
                note = "Reading it…"
                scope.launch {
                    val read = runCatching { graph.spotifyMixes.fetch(id) }
                    val list = read.getOrNull()
                    note = when {
                        read.isFailure -> "Couldn't reach Spotify. Try again."
                        list == null -> "Spotify has no playlist at that link"
                        list.pairs.isEmpty() -> "That playlist is empty"
                        else -> {
                            graph.mixPrefs.spotifyLinks.set((ids + id).joinToString("\n"))
                            graph.mixes.rebuildSpotify()
                            typed = ""
                            null   // its row says "Getting it ready…" until it's on Home
                        }
                    }
                }
            }) { Text("Add") }
        }
        note?.let { Text(it, style = Type.RowSubtitle, color = p.inkMuted) }
    }
}

/**
 * Lossless downloads, as one switch. A lossless song is a FLAC from Soulseek, a network of people
 * sharing their music, which needs an account, and an account there is nothing but a name nobody has
 * taken: the server registers it the first time anyone signs in with it. So turning the switch on
 * makes one, and nobody has to learn what Soulseek is to get a FLAC. Someone with an account can use
 * theirs. The password lives in the core's own config, never in settings.
 */
@Composable
internal fun Lossless() {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val lossless by graph.settings.losslessDownloads.flow.collectAsState(initial = false)
    val user by graph.settings.soulseekUser.flow.collectAsState(initial = "")
    val status by com.verza.data.downloads.Soulseek.status.collectAsState()
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var own by remember { mutableStateOf(false) }

    /** Signs in as [who]; true when it worked. [made] is an account Verza is making, not the listener's own. */
    suspend fun signIn(who: String, pass: String, made: Boolean): Boolean {
        busy = true
        note = "Setting up…"
        com.verza.data.downloads.Soulseek.login(context, who, pass)
        val answer = kotlinx.coroutines.withTimeoutOrNull(30_000) {
            com.verza.data.downloads.Soulseek.status.first { it.online || it.error != null }
        }
        busy = false
        if (answer?.online != true) {
            if (!made) note = answer?.error ?: "Couldn't reach Soulseek. Try again."
            return false
        }
        graph.settings.soulseekUser.set(who)
        graph.settings.losslessDownloads.set(true)
        own = false
        note = if (made) "Lossless is on. Songs come from Soulseek, where people share their music. Verza set up an account for you." else null
        return true
    }

    Column {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !busy) {
                scope.launch {
                    when {
                        lossless -> { graph.settings.losslessDownloads.set(false); note = null }
                        user.isNotBlank() -> graph.settings.losslessDownloads.set(true)
                        // A made name can be taken already; a second one almost never is.
                        !signIn(madeName(), randomText(20), true) && !signIn(madeName(), randomText(20), true) ->
                            note = "Couldn't reach Soulseek. Check your connection and try again."
                    }
                }
            }.semantics(mergeDescendants = true) { role = Role.Switch; stateDescription = if (lossless) "On" else "Off" }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Download in lossless", style = Type.RowTitle, color = p.ink)
                Text(
                    "FLAC, as good as the original. About 30 MB a song.",
                    style = Type.RowSubtitle, color = p.inkMuted,
                )
            }
            Switch(checked = lossless, onCheckedChange = null, enabled = !busy)
        }
        note?.let { Text(it, style = Type.RowSubtitle, color = p.inkMuted, modifier = Modifier.padding(bottom = 4.dp)) }
        if (user.isNotBlank()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Soulseek account: $user", style = Type.RowSubtitle, color = p.ink)
                Text(
                    when {
                        status.online -> "Connected"
                        status.error != null -> status.error.orEmpty()
                        status.state == "connecting" -> "Connecting"
                        else -> "Connects when a lossless download starts"
                    },
                    style = Type.RowSubtitle, color = p.inkMuted,
                )
            }
            TextButton(onClick = { own = !own }) { Text("Use my own") }
            TextButton(onClick = {
                com.verza.data.downloads.Soulseek.logout(context)
                scope.launch { graph.settings.soulseekUser.set(""); graph.settings.losslessDownloads.set(false) }
            }) { Text("Sign out") }
        } else TextButton(onClick = { own = !own }, modifier = Modifier.padding(start = 0.dp)) { Text("I have a Soulseek account") }
        if (own) {
            OutlinedTextField(name, { name = it; note = null }, singleLine = true, enabled = !busy, placeholder = { Text("Soulseek username") },
                shape = Corner, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                OutlinedTextField(password, { password = it; note = null }, singleLine = true, enabled = !busy, placeholder = { Text("Password") },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = Corner, modifier = Modifier.weight(1f))
                TextButton(enabled = !busy && name.isNotBlank() && password.isNotEmpty(), onClick = {
                    scope.launch { if (signIn(name.trim(), password, false)) password = "" }
                }) { Text("Sign in") }
            }
        }
    }
}

private val NameWords = listOf("amber", "birch", "cedar", "delta", "ember", "fjord", "grove", "heron", "indigo", "juniper", "kestrel", "linden",
    "maple", "north", "onyx", "pine", "quartz", "river", "sable", "tidal", "umber", "violet", "willow", "zephyr")
private val random = java.security.SecureRandom()
private fun randomText(n: Int) = (1..n).map { "abcdefghijklmnopqrstuvwxyz0123456789"[random.nextInt(36)] }.joinToString("")
/** A name nobody is likely to have: two words and four characters. */
private fun madeName() = NameWords[random.nextInt(NameWords.size)] + "_" + NameWords[random.nextInt(NameWords.size)] + "_" + randomText(4)

/**
 * Your library as a file: export it, import one (the old app's backups too), choose where downloads
 * go, and reset the listening log. The sign-in is never in the file.
 */
@Composable
private fun LibraryFile() {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    var note by remember { mutableStateOf<String?>(null) }
    var resetting by remember { mutableStateOf(false) }
    val export = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            note = runCatching {
                val text = graph.backup.export()
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) } }
                "Saved"
            }.getOrElse { "Couldn't save the file" }
        }
    }
    val import = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            note = runCatching {
                val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
                val r = graph.backup.import(text)
                "Added ${r.playlists} playlists and ${r.plays} listens, from ${r.songs} songs"
            }.getOrElse { "That isn't a Verza backup" }
        }
    }
    Column {
        Action("Export", "Playlists, likes and listening, to a file") { export.launch("verza-library.json") }
        Hairline()
        Action("Import", "From this app or the old one") { import.launch(arrayOf("application/json", "text/plain", "*/*")) }
        Hairline()
        Action("Reset listening stats", "Likes, playlists and downloads stay") { resetting = true }
        note?.let { Text(it, style = Type.RowSubtitle, color = p.accent) }
    }
    if (resetting) androidx.compose.material3.AlertDialog(
        onDismissRequest = { resetting = false },
        title = { Text("Reset listening stats?") },
        text = { Text("Your play history goes. Likes, playlists and downloads stay.") },
        confirmButton = { TextButton(onClick = { resetting = false; scope.launch { graph.db.stats().clearAll(); note = "Listening stats reset" } }) { Text("Reset") } },
        dismissButton = { TextButton(onClick = { resetting = false }) { Text("Cancel") } },
    )
}

/** Where downloads are saved: Music/Verza, or a folder you choose (kept across restarts). */
@Composable
private fun SaveTo() {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val folder by graph.settings.downloadFolder.flow.collectAsState(initial = "")
    val chooseFolder = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        // Kept across restarts, or the folder is forgotten the next time the phone reboots.
        context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        scope.launch { graph.settings.downloadFolder.set(uri.toString()) }
    }
    NavRow(null, "Save music to", if (folder.isBlank()) "Music/Verza" else (android.net.Uri.parse(folder).lastPathSegment?.substringAfter(':') ?: "A folder you chose")) { chooseFolder.launch(null) }
}
