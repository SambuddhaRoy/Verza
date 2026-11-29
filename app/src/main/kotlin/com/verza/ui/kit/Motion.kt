package com.verza.ui.kit

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/*
 * The app's motion, with the desktop's numbers (style.css, :root), so the two move alike. What comes
 * and goes eases out, most of the move up front, so it reads as quick; what moves between two places
 * on screen eases in and out. Springs wherever they'll do, so a movement interrupted carries on from
 * where it is: settle has no bounce, give overshoots about 5%, and pop, 16%, is kept for a like. A
 * press answers at once. What's done all day (changing tab, play and pause) happens without a show,
 * and with Remove animations on, nothing moves by itself.
 */

/** Things arriving and leaving. */
val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** Things moving between two places on screen, or changing where they are. */
val EaseInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

/** Milliseconds to arrive, and to leave, which is quicker. */
const val ENTER = 240
const val EXIT = 160

fun <T> enterTween() = tween<T>(ENTER, easing = EaseOut)
fun <T> exitTween() = tween<T>(EXIT, easing = EaseOut)

/** No bounce: a sheet, a page, anything that travels. */
fun <T> settle(visibilityThreshold: T? = null) = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = visibilityThreshold)

/** A slight overshoot: something let go of, or turning on. */
fun <T> give() = spring<T>(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)

/** A real bounce, for a like. */
fun <T> pop() = spring<T>(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow)

/** Gives a little under the finger at once, and springs back when let go. */
@Composable
fun Modifier.squish(source: InteractionSource, by: Float = 0.95f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) by else 1f, if (pressed) spring(stiffness = Spring.StiffnessHigh) else give(), label = "squish")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

/**
 * Pops when [key] changes (not when it first shows): a heart filling or emptying on [pop], play turning
 * to pause on [give], from a little smaller ([from]). Nothing waits on it, so even keys pressed all day
 * keep it.
 */
@Composable
fun Modifier.popOn(key: Any?, from: Float = 0.8f, spring: androidx.compose.animation.core.SpringSpec<Float> = pop()): Modifier {
    val scale = remember { Animatable(1f) }
    var seen by remember { mutableStateOf<Any?>(Unseen) }
    LaunchedEffect(key) {
        if (seen === Unseen) { seen = key; return@LaunchedEffect }
        seen = key
        scale.snapTo(from)
        scale.animateTo(1f, spring)
    }
    return this.graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

private object Unseen

/**
 * Remove animations is on (the system's animator duration scale is 0). Compose's own animations jump
 * to their end then; this is for what moves by itself: the flowing ground, a title scrolling by, a
 * symbol breathing, the tilt.
 */
@Composable
fun rememberStill(): Boolean {
    val context = LocalContext.current
    return remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * Back on a sheet that drops away downward: it follows a back swipe as it's made, down by up to
 * [reach] px through [offset]. Let go, it closes; called off, it comes back up. A back press with no
 * swipe closes it at once.
 */
@Composable
fun SheetBack(offset: Animatable<Float, AnimationVector1D>, reach: Float, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    PredictiveBackHandler { progress ->
        try {
            progress.collect { offset.snapTo(reach * it.progress) }
            onClose()
        } catch (e: CancellationException) {
            scope.launch { offset.animateTo(0f, settle()) }
            throw e
        }
    }
}

/**
 * A small physical tick, the kind the system's own keys give ([android.view.HapticFeedbackConstants]):
 * a key press by default, `CLOCK_TICK` for moving between tabs, `CONFIRM` for something kept (a like).
 * Nothing happens when the listener has turned touch feedback off; the system checks.
 */
@androidx.compose.runtime.Composable
fun rememberTick(kind: Int = android.view.HapticFeedbackConstants.KEYBOARD_TAP): () -> Unit {
    val view = androidx.compose.ui.platform.LocalView.current
    return androidx.compose.runtime.remember(view, kind) { { view.performHapticFeedback(kind); Unit } }
}

/** A tick for keeping something: `CONFIRM` where there is one (Android 11), else a key press. */
val ConfirmTick: Int = if (android.os.Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.KEYBOARD_TAP
