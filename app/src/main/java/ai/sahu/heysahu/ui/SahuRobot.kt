package ai.sahu.heysahu.ui

import ai.sahu.heysahu.R
import ai.sahu.heysahu.core.Mood
import ai.sahu.heysahu.core.SahuState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

// The blank visor inside sahu_robot.webp, as fractions of the 1024 px image (measured from the PNG).
private val VISOR = Rect(left = 0.267f, top = 0.175f, right = 0.730f, bottom = 0.477f)
private const val FLOAT_PERIOD_S = 3f

private val SahuState.a11yLabel: String
    get() = when (this) {
        SahuState.Idle -> "ready"
        SahuState.Listening -> "listening"
        SahuState.Thinking -> "thinking"
        is SahuState.Speaking -> "speaking"
        is SahuState.Error -> "error: $msg"
    }
private val CaringPink = Color(0xFFF2A7C3)

private fun glowStops(glow: Color, k: Float) =
    listOf(Color.White.copy(alpha = 0.55f * k), glow.copy(alpha = 0.85f * k), glow.copy(alpha = 0.25f * k), Color.Transparent)
/** Head/body boundary (fraction of the image height), just above the neck collar. Head crop = HEAD_RECT. */
private const val NECK = 0.528f
/** The head as the launcher/splash icons crop it (design/tools/make_icons.py HEAD), as fractions of the image. */
internal val HEAD_RECT = Rect(left = 165f / 1024, top = 66f / 1024, right = 855f / 1024, bottom = 548f / 1024)

/**
 * The robot with a Compose-drawn face, floating over a state-colored glow. Square; size it with [modifier].
 * [level] = mic level 0..1 (Listening eyes). Speaking mouth: [speakLevel] (real level of the voice audio) when
 * non-null, else [wordPulse] (increments per spoken word). Intro only: [faceAlpha] fades the face in,
 * [blinkOverride] replaces the random blink. With "Remove animations" on, the robot neither floats nor blinks.
 */
@Composable
fun SahuRobot(
    state: SahuState,
    level: Float,
    wordPulse: Long,
    speakLevel: Float?,
    modifier: Modifier = Modifier,
    faceAlpha: Float = 1f,
    blinkOverride: Float? = null,
    bodyAlpha: Float = 1f,
    mood: Mood = Mood.NEUTRAL,
) {
    val image = ImageBitmap.imageResource(R.drawable.sahu_robot)
    val reduceMotion = rememberReduceMotion()
    // Mood tints only the resting glow; Listening/Thinking/Speaking keep their state colours.
    val glow by animateColorAsState(if (state == SahuState.Idle && mood == Mood.CARING) CaringPink else state.glowColor, tween(700), label = "glow")
    val glowStrength by animateFloatAsState(if (mood == Mood.SLEEPY) 0.4f else 1f, tween(1_200), label = "glowStrength")
    val eyeLift by animateFloatAsState(
        when (mood) { Mood.EXCITED -> 0.62f; Mood.CARING -> 0.3f; Mood.SLEEPY -> 0.06f; else -> 0.5f }, tween(600), label = "eyeLift",
    )
    val smile by animateFloatAsState(
        when (mood) { Mood.EXCITED -> 0.07f; Mood.CARING -> 0.035f; Mood.SLEEPY -> 0.012f; else -> 0.045f }, tween(600), label = "smile",
    )
    val floatDp by animateFloatAsState(
        when (mood) { Mood.EXCITED -> 12f; Mood.CARING -> 4f; Mood.SLEEPY -> 2.5f; else -> 6f }, tween(800), label = "float",
    )
    val period by rememberUpdatedState(
        when (mood) { Mood.EXCITED -> 1.4f; Mood.CARING -> 4.5f; Mood.SLEEPY -> 5f; else -> FLOAT_PERIOD_S },
    )
    // Expressions cross-fade by weight, so state changes morph instead of snapping.
    val idleW by animateFloatAsState(if (state == SahuState.Idle) 1f else 0f, tween(350), label = "idle")
    val listenW by animateFloatAsState(if (state == SahuState.Listening) 1f else 0f, tween(350), label = "listen")
    val thinkW by animateFloatAsState(if (state == SahuState.Thinking) 1f else 0f, tween(350), label = "think")
    val speakW by animateFloatAsState(if (state is SahuState.Speaking) 1f else 0f, tween(350), label = "speak")
    val errorW by animateFloatAsState(if (state is SahuState.Error) 1f else 0f, tween(350), label = "error")

    var time by remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableFloatStateOf(0f) } // float cycle; advanced per frame so a period change never jumps
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        var last = start
        while (true) withFrameNanos {
            time = (it - start) / 1_000_000_000f
            phase += (it - last) / 1_000_000_000f * 2f * PI.toFloat() / period
            last = it
        }
    }
    val blink = remember { Animatable(0f) }
    LaunchedEffect(reduceMotion, blinkOverride != null) {
        while (!reduceMotion && blinkOverride == null) {
            delay(Random.nextLong(3_000, 5_001))
            blink.animateTo(1f, tween(90))
            blink.animateTo(0f, tween(140))
        }
    }
    // Mouth flaps open on each word TTS reports, then settles half-closed.
    val mouth = remember { Animatable(0f) }
    var lastWordAt by remember { mutableFloatStateOf(-10f) }
    LaunchedEffect(wordPulse) {
        if (wordPulse == 0L) return@LaunchedEffect
        lastWordAt = time
        mouth.animateTo(1f, tween(70))
        mouth.animateTo(0.25f, tween(260))
    }
    val voiceLevel by animateFloatAsState(speakLevel ?: 0f, tween(60), label = "voice")
    val floatPx = if (reduceMotion) 0f else with(LocalDensity.current) { floatDp.dp.toPx() }
    val bob = { sin(phase) } // -1..1

    Box(modifier.aspectRatio(1f)) {
        Canvas(Modifier.matchParentSize().graphicsLayer { alpha = bodyAlpha }) {
            // Faint halo behind the robot, as in the mockup.
            drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.05f), Color.Transparent), center, size.minDimension * 0.5f),
                radius = size.minDimension * 0.5f,
            )
            // Glow ellipse under the robot; tightens as the robot rises.
            val b = bob()
            val w = size.width * 0.72f * (1f + 0.06f * b)
            val c = Offset(size.width / 2, size.height * 0.93f)
            withTransform({ scale(1f, 0.14f, pivot = c) }) {
                drawCircle(
                    Brush.radialGradient(
                        glowStops(glow, glowStrength * if (mood == Mood.CARING) 0.75f + 0.25f * sin(time * 2f * PI.toFloat() / 4.5f) else 1f),
                        c, w / 2,
                    ),
                    radius = w / 2, center = c,
                )
            }
        }
        Box(Modifier.matchParentSize().graphicsLayer { translationY = bob() * floatPx }) {
            // Head and body drawn separately so the intro can show the head alone (matching the splash icon).
            Canvas(Modifier.matchParentSize().semantics { contentDescription = "Sahu, ${state.a11yLabel}" }) {
                val dst = IntSize(size.width.toInt(), size.height.toInt())
                val neck = size.height * NECK
                clipRect(bottom = neck) { drawImage(image, dstSize = dst, filterQuality = FilterQuality.High) }
                if (bodyAlpha > 0.01f) clipRect(top = neck) { drawImage(image, dstSize = dst, alpha = bodyAlpha, filterQuality = FilterQuality.High) }
            }
            Canvas(Modifier.matchParentSize()) {
                val v = Rect(VISOR.left * size.width, VISOR.top * size.height, VISOR.right * size.width, VISOR.bottom * size.height)
                val mouthOpen = if (speakLevel != null) {
                    voiceLevel
                } else {
                    // Some TTS engines never report word ranges; keep the mouth moving anyway.
                    val fallback = if (time - lastWordAt > 0.7f) abs(sin(time * 11f) * 0.7f + sin(time * 17.3f) * 0.3f) * 0.6f else 0f
                    max(mouth.value, fallback)
                }
                val f = faceAlpha
                drawFace(v, time, blinkOverride ?: blink.value, level, mouthOpen, eyeLift, smile, idleW * f, listenW * f, thinkW * f, speakW * f, errorW * f)
            }
        }
    }
}

private fun DrawScope.drawFace(
    v: Rect, t: Float, blink: Float, micLevel: Float, mouthOpen: Float,
    eyeLift: Float, smile: Float,
    idleW: Float, listenW: Float, thinkW: Float, speakW: Float, errorW: Float,
) {
    val ew = v.width * 0.17f // eye width
    val stroke = v.width * 0.032f
    val eyeY = v.top + v.height * 0.44f
    val mouthY = v.top + v.height * 0.72f
    val eyes = listOf(v.center.x - v.width * 0.21f, v.center.x + v.width * 0.21f)

    // Idle: smiling ∩ eyes that blink, small smile. Speaking keeps the eyes, no blink.
    val arcW = idleW + speakW
    if (arcW > 0.01f) {
        val lift = 1f - blink * idleW / max(arcW, 0.01f)
        eyes.forEach { x ->
            glowStroke(Path().apply {
                moveTo(x - ew / 2, eyeY + ew * 0.12f)
                quadraticTo(x, eyeY - ew * eyeLift * lift, x + ew / 2, eyeY + ew * 0.12f)
            }, Cyan, stroke, arcW)
        }
    }
    if (idleW > 0.01f) glowStroke(Path().apply {
        moveTo(v.center.x - v.width * 0.05f, mouthY)
        quadraticTo(v.center.x, mouthY + v.width * smile, v.center.x + v.width * 0.05f, mouthY)
    }, Cyan, stroke * 0.85f, idleW)

    // Listening: wide oval eyes that swell with the mic level, little "o" mouth.
    if (listenW > 0.01f) {
        val grow = 1f + 0.25f * micLevel
        eyes.forEach { x -> glowOval(Offset(x, eyeY), Size(ew * 0.6f * grow, ew * 0.95f * grow), Cyan, listenW) }
        glowStroke(Path().apply { addOval(Rect(Offset(v.center.x, mouthY), v.width * (0.022f + 0.012f * micLevel))) }, Cyan, stroke * 0.8f, listenW)
    }

    // Thinking: eyes glance up, three bouncing dots.
    if (thinkW > 0.01f) {
        eyes.forEach { x -> glowOval(Offset(x + ew * 0.1f, eyeY - v.height * 0.1f), Size(ew * 0.45f, ew * 0.6f), Cyan, thinkW) }
        for (i in 0 until 3) {
            val hop = max(0f, sin(t * 6f - i * 0.9f)) * v.height * 0.05f
            glowOval(Offset(v.center.x + (i - 1) * v.width * 0.065f, mouthY - hop), Size(stroke * 1.3f, stroke * 1.3f), Cyan, thinkW)
        }
    }

    // Speaking: mouth from the played audio's level (sherpa) or word callbacks (Android TTS).
    if (speakW > 0.01f) {
        glowOval(Offset(v.center.x, mouthY), Size(v.width * 0.12f, v.width * (0.015f + 0.07f * mouthOpen)), Cyan, speakW)
    }

    // Error: flat eyes, slight frown.
    if (errorW > 0.01f) {
        eyes.forEach { x ->
            glowStroke(Path().apply { moveTo(x - ew * 0.4f, eyeY); lineTo(x + ew * 0.4f, eyeY) }, Red, stroke, errorW)
        }
        glowStroke(Path().apply {
            moveTo(v.center.x - v.width * 0.05f, mouthY + v.width * 0.02f)
            quadraticTo(v.center.x, mouthY - v.width * 0.02f, v.center.x + v.width * 0.05f, mouthY + v.width * 0.02f)
        }, Red, stroke * 0.85f, errorW)
    }
}

private fun DrawScope.glowStroke(path: Path, color: Color, width: Float, alpha: Float) {
    drawPath(path, color.copy(alpha = 0.22f * alpha), style = Stroke(width * 3.2f, cap = StrokeCap.Round))
    drawPath(path, color.copy(alpha = alpha), style = Stroke(width, cap = StrokeCap.Round))
}

private fun DrawScope.glowOval(center: Offset, size: Size, color: Color, alpha: Float) {
    val halo = Size(size.width * 1.9f, size.height * 1.6f)
    drawOval(color.copy(alpha = 0.18f * alpha), Offset(center.x - halo.width / 2, center.y - halo.height / 2), halo)
    drawOval(color.copy(alpha = alpha), Offset(center.x - size.width / 2, center.y - size.height / 2), size)
}
