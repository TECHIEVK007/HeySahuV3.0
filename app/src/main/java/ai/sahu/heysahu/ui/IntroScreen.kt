package ai.sahu.heysahu.ui

import ai.sahu.heysahu.core.SahuState
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Cold-start intro length; the crossfade into Home adds ~250 ms. */
internal const val INTRO_MS = 1_300
/** With "Remove animations" on: a static frame for this long, then a cut to Home. */
internal const val STATIC_INTRO_MS = 600

/**
 * Head width in the system splash: the icon view is 288 dp (core-splashscreen, no icon background) and
 * splash_icon.webp puts the head 520 px wide on an 864 px canvas (design/tools/make_icons.py).
 */
private const val SPLASH_HEAD_DP = 288f * 520f / 864f

/** True when the user turned on Settings › Accessibility › Remove animations (animator scale 0). */
@Composable
internal fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/**
 * Starts exactly where the system splash ends — the robot's head at the splash icon's size and position, already
 * smiling — then the body and floor glow fade in as it settles, it blinks once, and "HeySahu" fades in.
 * Needs edge-to-edge (MainActivity) so the window center matches the splash. Tap anywhere to skip.
 */
@Composable
fun IntroScreen(onDone: () -> Unit) {
    val reduceMotion = rememberReduceMotion()
    val progress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (reduceMotion) delay(STATIC_INTRO_MS.toLong()) else progress.animateTo(1f, tween(INTRO_MS, easing = LinearEasing))
        onDone()
    }
    val p = progress.value
    fun phase(from: Float, to: Float) = ((p - from) / (to - from)).coerceIn(0f, 1f)
    val settle = FastOutSlowInEasing.transform(phase(0f, 0.45f)) // splash pose → final pose
    val body = 0.25f + 0.75f * FastOutSlowInEasing.transform(phase(0f, 0.4f))
    val blink = phase(0.55f, 0.7f).let { if (it < 0.5f) it * 2 else (1 - it) * 2 } // one closed-open blink
    val title = FastOutSlowInEasing.transform(phase(0.5f, 0.85f))

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Skip intro", onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        val robot = min(maxWidth * 0.62f, 320.dp)
        val finalY = (-28).dp // robot + title block centered together
        // Start pose: scaled so the head is the splash head's width, shifted so the head's center is the window's.
        val startScale = SPLASH_HEAD_DP / (HEAD_RECT.width * robot.value)
        val startX = -(HEAD_RECT.center.x - 0.5f) * robot.value * startScale
        val startY = -(HEAD_RECT.center.y - 0.5f) * robot.value * startScale - finalY.value

        SahuRobot(
            SahuState.Idle, level = 0f, wordPulse = 0L, speakLevel = null,
            blinkOverride = blink, bodyAlpha = body,
            modifier = Modifier
                .offset(y = finalY)
                .size(robot)
                .graphicsLayer {
                    val s = startScale + (1f - startScale) * settle
                    scaleX = s
                    scaleY = s
                    translationX = (startX * (1f - settle)).dp.toPx()
                    translationY = (startY * (1f - settle)).dp.toPx()
                },
        )
        Text(
            buildAnnotatedString {
                append("Hey")
                withStyle(SpanStyle(color = Cyan)) { append("Sahu") }
            },
            color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .offset(y = finalY + robot / 2 + 34.dp)
                .graphicsLayer {
                    alpha = title
                    translationY = (1 - title) * 12.dp.toPx()
                },
        )
    }
}
