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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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

/** True when the user turned on Settings › Accessibility › Remove animations (animator scale 0). */
@Composable
internal fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Robot fades/scales in over its floor glow, eyes switch on and blink once, title fades in. Tap anywhere to skip. */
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
    val appear = FastOutSlowInEasing.transform(phase(0f, 0.4f)) // robot + glow
    val eyes = phase(0.35f, 0.5f) // visor "turns on"
    val blink = phase(0.6f, 0.75f).let { if (it < 0.5f) it * 2 else (1 - it) * 2 } // one closed-open blink
    val title = FastOutSlowInEasing.transform(phase(0.5f, 0.85f))

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Skip intro", onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        val robotSize = min(maxWidth * 0.62f, 320.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SahuRobot(
                SahuState.Idle, level = 0f, wordPulse = 0L, speakLevel = null,
                faceAlpha = eyes, blinkOverride = blink,
                modifier = Modifier
                    .size(robotSize)
                    .graphicsLayer {
                        alpha = appear
                        val s = 0.85f + 0.15f * appear
                        scaleX = s
                        scaleY = s
                    },
            )
            Spacer(Modifier.height(16.dp))
            Text(
                buildAnnotatedString {
                    append("Hey")
                    withStyle(SpanStyle(color = Cyan)) { append("Sahu") }
                },
                color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.graphicsLayer {
                    alpha = title
                    translationY = (1 - title) * 12.dp.toPx()
                },
            )
        }
    }
}
