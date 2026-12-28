package com.verza.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import com.verza.ui.kit.enterTween
import com.verza.ui.kit.exitTween
import com.verza.ui.kit.settle
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.verza.graph
import com.verza.ui.home.HomePage
import com.verza.ui.kit.Glassed
import com.verza.ui.kit.LocalDockHeight
import com.verza.ui.kit.LocalOpen
import com.verza.ui.library.LibraryPage
import com.verza.ui.look.DockState
import com.verza.ui.look.LocalLook
import com.verza.ui.look.growFade
import com.verza.ui.look.growFrom
import com.verza.ui.look.Tab
import com.verza.ui.nowplaying.LyricsPage
import com.verza.ui.nowplaying.NowPlayingPage
import com.verza.ui.page.PageScreen
import com.verza.ui.search.SearchPage
import com.verza.ui.settings.EqualizerPage
import com.verza.ui.settings.SettingsPage
import com.verza.ui.signin.SignIn
import com.verza.ui.signin.Welcome
import com.verza.ui.theme.LocalPalette
import kotlinx.coroutines.launch

/** The dock's places, in its order. Search is last; some looks set it apart. */
private val Tabs = listOf(
    Tab("home", "Home", Icons.Rounded.Home, idle = Icons.Outlined.Home),
    Tab("library", "Library", Icons.Rounded.LibraryMusic, idle = Icons.Outlined.LibraryMusic),
    Tab("random", "Random", Icons.Rounded.Casino, idle = Icons.Outlined.Casino),
    Tab("sound", "Your Sound", Icons.Rounded.GraphicEq, idle = Icons.Outlined.GraphicEq),
    Tab("search", "Search", Icons.Rounded.Search, search = true, idle = Icons.Outlined.Search),
)

private fun isTab(entry: androidx.navigation.NavBackStackEntry) = entry.destination.route == "tabs"

/**
 * One of the five places: placed (and so drawn and touchable) only while it's the one shown, fading in
 * quickly as it comes. Hidden, it stays composed, scrolled where it was.
 */
@Composable
private fun Place(shown: Boolean, content: @Composable () -> Unit) {
    val alpha by androidx.compose.animation.core.animateFloatAsState(
        if (shown) 1f else 0f, androidx.compose.animation.core.tween(if (shown) 150 else 0, easing = com.verza.ui.kit.EaseOut), label = "place",
    )
    Box(
        Modifier.fillMaxSize()
            .layout { m, c -> val p = m.measure(c); layout(p.width, p.height) { if (shown) p.place(0, 0) } }
            .graphicsLayer { this.alpha = alpha },
    ) { CompositionLocalProvider(com.verza.ui.kit.LocalShown provides shown, content = content) }
}

/** The whole app: the pages over the look's ground, and the look's dock floating over them. */

@Composable
fun Shell() {
    val nav = rememberNavController()
    val p = LocalPalette.current
    val look = LocalLook.current
    val context = LocalContext.current
    val player = context.graph.player
    val now by player.state.collectAsState()
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // What the dock covers at the foot, so a list's last row clears it.
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    val dock = inset + look.dockHeight(now.song != null, wide)
    val open: (String) -> Unit = { id -> nav.navigate("page/$id") }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var lyricsOpen by rememberSaveable { mutableStateOf(false) }
    var standbyOpen by rememberSaveable { mutableStateOf(false) }
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    // The five places live side by side, each kept once opened. Through Navigation each was built afresh
    // on every switch (saved state restored into a new composition): every list, cover and lookup again.
    var tab by rememberSaveable { mutableStateOf("home") }
    var opened by rememberSaveable { mutableStateOf(listOf("home")) }
    val goTab: (String) -> Unit = { t ->
        // The tab you're in takes you back to it from a page opened there; another brings back where you were in it.
        if (route != "tabs") nav.popBackStack("tabs", inclusive = false)
        tab = t; if (t !in opened) opened = opened + t
    }
    // Under an open Now Playing or Lyrics nothing shows, so nothing is drawn; it stays composed for the way back.
    val sheet = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    val lyricsSheet = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    val covered = (sheet.isIdle && sheet.currentState) || (lyricsSheet.isIdle && lyricsSheet.currentState)
    // A look can be dark while the system is light, or the other way: the status bar follows the look.
    com.verza.ui.kit.BarIcons(light = p.dark)
    // Your year (ui/year): whether there's one to show, read once as the app opens.
    val yearUi = remember { com.verza.ui.year.YearUi() }
    val miniAt = remember { com.verza.ui.look.MiniPlayerAt() }
    LaunchedEffect(Unit) { yearUi.peek = runCatching { context.graph.year.peek(com.verza.data.year.Year.shown()) }.getOrNull() }
    CompositionLocalProvider(com.verza.ui.year.LocalYear provides yearUi, com.verza.ui.look.LocalMiniPlayerAt provides miniAt) {
    // No background here: Glassed paints the ground, and one more full-screen fill a frame was for nothing.
    Box(Modifier.fillMaxSize()) {
        Glassed(
            ground = p.canvas,
            modifier = Modifier.fillMaxSize().then(if (covered) Modifier.drawWithContent {} else Modifier),
            content = {
                look.Backdrop(Modifier.fillMaxSize())
                CompositionLocalProvider(LocalDockHeight provides dock, LocalOpen provides open) {
                    val inStep = androidx.compose.animation.core.tween<Float>(com.verza.ui.kit.ENTER, easing = androidx.compose.animation.core.LinearEasing)
                    NavHost(
                        navController = nav,
                        startDestination = "tabs",
                        modifier = Modifier.fillMaxSize().statusBarsPadding(),
                        // Between tabs, a quick fade through and no travel: it's done all day, so it's over almost as
                        // it starts, but it isn't a hard cut (the old tab is all but gone before the new one shows,
                        // so the two are never drawn over each other). Into a page (an album, Settings), it comes in
                        // from the right as the one under it fades; back, it goes out that way as the one under it
                        // comes back, the two fading in step with a back swipe, which can be called off halfway.
                        enterTransition = { if (isTab(targetState)) fadeIn(androidx.compose.animation.core.tween(150, delayMillis = 50, easing = com.verza.ui.kit.EaseOut)) else slideInHorizontally(settle()) { it / 6 } + fadeIn(enterTween()) },
                        exitTransition = { if (isTab(targetState)) fadeOut(androidx.compose.animation.core.tween(70, easing = com.verza.ui.kit.EaseOut)) else fadeOut(exitTween()) },
                        popEnterTransition = { fadeIn(inStep) },
                        popExitTransition = { slideOutHorizontally(settle()) { it / 6 } + fadeOut(inStep) },
                    ) {
                        composable("tabs") {
                            // First, so a page's own back (Library's open section) is asked before this one.
                            androidx.activity.compose.BackHandler(tab != "home") { tab = "home" }
                            Box(Modifier.fillMaxSize()) {
                                Tabs.forEach { t ->
                                    if (t.route in opened) androidx.compose.runtime.key(t.route) {
                                        Place(shown = tab == t.route) {
                                            when (t.route) {
                                                "home" -> HomePage(onOpen = open, onSettings = { nav.navigate("settings") })
                                                "search" -> SearchPage(onOpen = open)
                                                "library" -> LibraryPage(onOpen = open)
                                                "random" -> com.verza.ui.random.RandomPage()
                                                else -> Column(Modifier.fillMaxSize()) {
                                                    com.verza.ui.kit.Masthead("Your Sound")
                                                    com.verza.ui.library.YourSound()
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        composable("settings") { SettingsPage(onBack = { nav.popBackStack() }, onSignIn = { nav.navigate("signin") }, onEqualizer = { nav.navigate("equalizer") }) }
                        composable("equalizer") { EqualizerPage(onBack = { nav.popBackStack() }) }
                        composable("signin") { SignIn(onDone = { nav.popBackStack() }) }
                        composable("page/{id}") { entry ->
                            PageScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, onOpen = open)
                        }
                    }
                }
            },
            glass = {
                if (look.edgeFade) {
                    // The edges: lists soften into the status bar and under the dock, rather than being cut.
                    // (Random's own picture goes up to the top of the screen; it fades what scrolls itself.)
                    if (route != "tabs" || tab != "random") Box(Modifier.statusBarsPadding().fillMaxWidth().height(16.dp).background(Brush.verticalGradient(listOf(p.canvas, p.canvas.copy(alpha = 0f)))))
                    if (route != "signin") Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(dock + 16.dp).background(Brush.verticalGradient(0f to p.canvas.copy(alpha = 0f), 0.55f to p.canvas.copy(alpha = 0.6f), 1f to p.canvas.copy(alpha = 0.96f))))
                }
                // Signing in is Google's page, whole; the dock would cover its foot.
                if (route != "signin") {
                    // The tab a page was opened from stays lit while it's showing.
                    val current = tab
                    val downloads by context.graph.downloads.progress.collectAsState()
                    val state = remember(current, now, downloads, route, wide) {
                        DockState(
                            tabs = Tabs,
                            current = current,
                            go = goTab,
                            now = now,
                            openPlayer = { playerOpen = true },
                            downloads = if (!downloads.running) null else
                                (if (downloads.sorting) "Sorting your downloads " else "Downloading ") + "${downloads.done + 1} of ${downloads.total}" + (downloads.current?.let { " · $it" } ?: ""),
                            wide = wide,
                        )
                    }
                    look.Dock(state, Modifier.align(Alignment.BottomCenter))
                }
            },
        )
        // Now Playing rises over everything from the mini player and drops back.
        // Flicks work from anywhere in the app: bringing the computer's music here needs nothing playing.
        val flick = com.verza.ui.nowplaying.FlickHandoff(playerOpen, openPlayer = { lyricsOpen = false; standbyOpen = false; playerOpen = true })
        sheet.targetState = playerOpen && now.song != null
        lyricsSheet.targetState = lyricsOpen && now.song != null
        // A flat look grows it out of the mini player (Material's container transform); with animations off, it fades.
        val still = com.verza.ui.kit.rememberStill()
        val grow = look.flat && !still
        AnimatedVisibility(
            sheet,
            enter = when { grow -> EnterTransition.None; look.flat -> fadeIn(enterTween()); else -> slideInVertically { it } },
            exit = when { grow -> ExitTransition.None; look.flat -> fadeOut(exitTween()); else -> slideOutVertically { it } },
        ) {
            val page: @Composable () -> Unit = { NowPlayingPage(flick, onClose = { playerOpen = false }, onOpen = open, onLyrics = { lyricsOpen = true }, onStandby = { standbyOpen = true }) }
            if (!grow) page() else {
                val shown = transition.animateFloat({ androidx.compose.animation.core.tween(if (targetState == EnterExitState.Visible) 500 else 350, easing = com.verza.ui.look.EmphasizedEasing) }, label = "grow") { if (it == EnterExitState.Visible) 1f else 0f }
                val media = look.nowPlaying(p)
                Box(Modifier.fillMaxSize().growFrom(miniAt, shown, media.scheme?.secondaryContainer ?: media.surface, media.canvas)) {
                    Box(Modifier.fillMaxSize().growFade(shown)) { page() }
                }
            }
        }
        AnimatedVisibility(lyricsSheet, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            LyricsPage(onClose = { lyricsOpen = false })
        }
        if (standbyOpen && now.song != null) com.verza.ui.nowplaying.Standby(onExit = { standbyOpen = false })
        com.verza.ui.year.YearOverlay()
        // The first launch of a new install: a welcome, signing in if wanted, then downloads and the
        // phone's music; an update from before those were asked about gets just those two, once. Read
        // as null until known, so an install that has seen it all never sees it flash past.
        val settings = context.graph.settings
        val onboarded by settings.onboarded.flow.collectAsState(initial = null)
        val musicSetUp by settings.musicSetUp.flow.collectAsState(initial = null)
        if ((onboarded == false || musicSetUp == false) && route != "signin") Welcome(account = onboarded == false, onSignIn = { nav.navigate("signin") })
        // What an update brought, once. A new install has nothing to compare with, so it's marked seen.
        val tourSeen by settings.tourSeen.flow.collectAsState(initial = null)
        val updated = remember { context.packageManager.getPackageInfo(context.packageName, 0).let { it.firstInstallTime != it.lastUpdateTime } }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val seen = { scope.launch { settings.tourSeen.set(com.verza.ui.signin.TOUR) }; Unit }
        if (onboarded == true && musicSetUp == true && route != "signin" && (tourSeen ?: com.verza.ui.signin.TOUR) < com.verza.ui.signin.TOUR) {
            if (updated) com.verza.ui.signin.Tour(onDone = seen)
            else LaunchedEffect(Unit) { seen() }
        }
        // In the year's season, its first start asks once whether to see it; later, it's on Home.
        val yearAsked by settings.yearAsked.flow.collectAsState(initial = null)
        val shown = com.verza.data.year.Year.shown()
        if (onboarded == true && musicSetUp == true && route != "signin" && yearUi.peek != null && com.verza.data.year.Year.inSeason() && yearAsked != null && yearAsked != shown) {
            com.verza.ui.year.YearAsk { see ->
                scope.launch { settings.yearAsked.set(shown) }
                if (see) yearUi.open = true
                else android.widget.Toast.makeText(context, "Your year stays on Home for when you want it", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    }
}
