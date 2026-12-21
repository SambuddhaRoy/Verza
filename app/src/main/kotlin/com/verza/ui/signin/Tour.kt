package com.verza.ui.signin

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.verza.R
import com.verza.ui.kit.Word
import com.verza.ui.kit.enterTween
import com.verza.ui.kit.exitTween
import com.verza.ui.kit.settle
import com.verza.ui.kit.sentence
import com.verza.ui.kit.takesTouches
import com.verza.ui.theme.LocalPalette
import com.verza.ui.theme.Type

/** Bump with new steps for the next release that has something worth walking through. */
const val TOUR = 28

private class Step(val title: String, val text: String, @DrawableRes val dark: Int, @DrawableRes val light: Int)

private val Steps = listOf(
    Step("Try a new design", "Switch to Expressive in Settings for colours from your music, playful shapes and livelier motion.", R.drawable.tour_expressive_dark, R.drawable.tour_expressive_light),
)

/** A picture of the app itself, in the theme on show, over a step of the welcome or the tour. */
@Composable
internal fun Shot(@DrawableRes dark: Int, @DrawableRes light: Int, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(16.dp)
    val edge = if (p.dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.1f)
    val picture = painterResource(if (p.dark) dark else light)
    // At most half the window's height, so a phone on its side still shows the words and the button.
    val tallest = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.5f).dp
    Image(
        picture, null, contentScale = ContentScale.Fit,
        modifier = modifier.heightIn(max = tallest).widthIn(max = 520.dp)
            .aspectRatio(picture.intrinsicSize.width / picture.intrinsicSize.height).clip(shape).border(0.5.dp, edge, shape),
    )
}

/** What an update brought, a step at a time, once: the welcome's page, with a picture of each thing over it. */
@Composable
fun Tour(onDone: () -> Unit) {
    val p = LocalPalette.current
    var i by rememberSaveable { mutableIntStateOf(0) }
    val last = i == Steps.lastIndex
    Column(
        Modifier.fillMaxSize().takesTouches().background(p.canvas).statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).padding(top = 48.dp, bottom = 28.dp),
    ) {
        // Each step comes in from the right as the last goes left.
        AnimatedContent(i, label = "step", transitionSpec = {
            (slideInHorizontally(settle()) { it / 3 } + fadeIn(enterTween())) togetherWith (slideOutHorizontally(settle()) { -it / 3 } + fadeOut(exitTween()))
        }) { at ->
            val step = Steps[at]
            Column {
                Shot(step.dark, step.light, Modifier.padding(bottom = 28.dp))
                if (Steps.size > 1) Text("${at + 1} of ${Steps.size}", style = Type.Small, color = p.inkMuted)
                Text(step.title.sentence(), style = Type.Masthead, color = p.ink, modifier = Modifier.padding(top = 4.dp))
                Text(step.text, style = Type.RowTitle, color = p.inkMuted, modifier = Modifier.padding(top = 12.dp))
            }
        }
        Row(Modifier.padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Word(if (last) "Done" else "Next", p.accent) { if (last) onDone() else i++ }
            if (!last) Word("Skip", onClick = onDone)
        }
    }
}
