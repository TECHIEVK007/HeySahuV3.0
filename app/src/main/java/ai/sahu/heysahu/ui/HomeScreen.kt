package ai.sahu.heysahu.ui

import ai.sahu.heysahu.R
import ai.sahu.heysahu.core.Mood
import ai.sahu.heysahu.core.SahuState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

private val ContentMaxWidth = 520.dp

@Composable
fun HomeContent(
    state: SahuState,
    caption: String,
    amplitude: Float,
    wakeRunning: Boolean,
    notice: String?,
    wordPulse: Long,
    speakLevel: Float?,
    replySource: String,
    onTalk: () -> Unit,
    onToggleWake: () -> Unit,
    mood: Mood = Mood.NEUTRAL,
    onPlanDay: () -> Unit = {},
    onLetsTalk: () -> Unit = {},
) {
    // Real mic level; only meaningful while the mic is open (it's 0 otherwise).
    val level by animateFloatAsState(amplitude, label = "level")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val short = maxHeight < 560.dp
        Column(
            Modifier.fillMaxSize().padding(horizontal = if (wide) 32.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The robot takes whatever height is left, so small screens shrink it rather than clip the controls.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                SahuRobot(state, level, wordPulse, speakLevel, mood = mood, modifier = Modifier.size(min(min(maxWidth * if (wide) 0.7f else 0.74f, maxHeight), if (wide) 460.dp else 380.dp)))
            }
            Text(
                buildAnnotatedString {
                    append("Hey, I’m ")
                    withStyle(SpanStyle(color = Cyan)) { append("Sahu.") }
                },
                color = TextPrimary, fontSize = if (wide) 38.sp else 32.sp, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                // Live transcript / reply while active, the mockup's prompt otherwise.
                when (state) {
                    SahuState.Listening, SahuState.Thinking, is SahuState.Speaking -> caption
                    else -> "What’s on your mind?"
                },
                color = TextSecondary, fontSize = if (wide) 20.sp else 17.sp, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = ContentMaxWidth).semantics { liveRegion = LiveRegionMode.Polite },
            )
            Spacer(Modifier.height(if (short) 10.dp else 16.dp))
            StatusPill(state, wakeRunning, notice, replySource)
            Spacer(Modifier.height(if (short) 12.dp else 20.dp))
            Row(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionCard(rememberVectorPainter(Icons.Outlined.DateRange), Cyan, "Plan my day", Modifier.weight(1f), onPlanDay)
                ActionCard(painterResource(R.drawable.ic_chat), Amber, "Let’s talk", Modifier.weight(1f), onLetsTalk)
            }
            Spacer(Modifier.height(if (short) 12.dp else 20.dp))
            MicRow(wakeRunning, level, onTalk, onToggleWake)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatusPill(state: SahuState, wakeRunning: Boolean, notice: String?, source: String) {
    val (dot, text) = when (state) {
        SahuState.Idle if notice != null -> Amber to notice
        SahuState.Idle -> Cyan to if (wakeRunning) "Listening for “Hey Sahu”" else "Ready when you are"
        SahuState.Listening -> Blue to "Listening…"
        SahuState.Thinking -> Violet to "Thinking… \u00b7 $source"
        is SahuState.Speaking -> Coral to "Speaking \u00b7 $source"
        is SahuState.Error -> Red to state.msg
    }
    Row(
        Modifier
            .clip(CircleShape)
            .background(CardBg)
            .border(1.dp, CardOutline, CircleShape)
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).drawBehind {
            drawCircle(dot.copy(alpha = 0.3f), radius = size.minDimension)
            drawCircle(dot)
        })
        Spacer(Modifier.width(10.dp))
        Text(text, color = TextPrimary.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ActionCard(icon: Painter, tint: Color, label: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(1.dp, CardOutline, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(9.dp))
        Text(label, color = TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextDim, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun MicRow(wakeRunning: Boolean, level: Float, onTalk: () -> Unit, onToggleWake: () -> Unit) {
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(
        0f, 2f * PI.toFloat(), infiniteRepeatable(tween(1_800, easing = LinearEasing), RepeatMode.Restart), label = "phase",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Waveform(phase, level, towardCenterIsEnd = true)
                Spacer(Modifier.width(8.dp))
                MicButton(wakeRunning, onTalk, onToggleWake)
                Spacer(Modifier.width(8.dp))
                Waveform(phase, level, towardCenterIsEnd = false)
            }
            // Placeholder: no action yet.
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardBg)
                    .border(1.dp, CardOutline, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_keyboard), "Keyboard input, coming soon", tint = TextSecondary, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        // Tap = talk now; long-press toggles the wake word (no room for another control in the layout).
        Text(
            if (wakeRunning) "Tap to talk · hold to stop “Hey Sahu”" else "Tap to talk · hold for “Hey Sahu”",
            color = TextDim, fontSize = 12.sp,
        )
    }
}

@Composable
private fun MicButton(wakeRunning: Boolean, onTalk: () -> Unit, onToggleWake: () -> Unit) {
    val ring = if (wakeRunning) Cyan else Cyan.copy(alpha = 0.75f)
    Box(
        Modifier
            .size(76.dp)
            .drawBehind {
                drawCircle(
                    Brush.radialGradient(listOf(Cyan.copy(alpha = if (wakeRunning) 0.35f else 0.18f), Color.Transparent), center, size.minDimension * 0.85f),
                    radius = size.minDimension * 0.85f,
                )
                // Outer ring of the double ring.
                drawCircle(Cyan.copy(alpha = 0.35f), radius = size.minDimension / 2 + 6.dp.toPx(), style = Stroke(1.5.dp.toPx()))
            }
            .clip(CircleShape)
            .background(Color(0xFF0F181E))
            .border(2.dp, ring, CircleShape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "Talk to Sahu",
                onLongClickLabel = if (wakeRunning) "Stop listening for Hey Sahu" else "Listen for Hey Sahu",
                onLongClick = onToggleWake,
                onClick = onTalk,
            )
            .semantics { contentDescription = "Talk to Sahu" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_mic), null, tint = TextPrimary, modifier = Modifier.size(30.dp))
    }
}

private val BAR_SHAPE = floatArrayOf(0.3f, 0.5f, 0.38f, 0.7f, 0.5f, 0.95f, 0.62f, 0.8f, 0.55f)

/** Nine bars, brightest next to the mic. Breathes gently; follows the mic level while listening. */
@Composable
private fun Waveform(phase: Float, level: Float, towardCenterIsEnd: Boolean, width: Dp = 64.dp) {
    Canvas(Modifier.size(width, 40.dp)) {
        val n = BAR_SHAPE.size
        val gap = size.width / n
        val barW = 3.dp.toPx()
        val energy = 0.6f + 0.4f * level
        for (i in 0 until n) {
            val k = if (towardCenterIsEnd) i else n - 1 - i // k = n-1 is next to the mic
            val wobble = 0.6f + 0.4f * sin(phase + k * 0.9f)
            val h = max(size.height * BAR_SHAPE[k] * wobble * energy, size.height * 0.2f)
            val x = gap * i + (gap - barW) / 2
            drawRoundRect(
                Cyan.copy(alpha = 0.25f + 0.6f * (k + 1) / n),
                topLeft = Offset(x, (size.height - h) / 2),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2),
            )
        }
    }
}
