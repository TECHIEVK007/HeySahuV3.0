package ai.sahu.heysahu.ui

import ai.sahu.heysahu.BuildConfig
import ai.sahu.heysahu.R
import ai.sahu.heysahu.core.DeviceProfile
import ai.sahu.heysahu.core.SahuState
import ai.sahu.heysahu.core.SahuViewModel
import ai.sahu.heysahu.service.WakeService
import ai.sahu.heysahu.wake.WakeDetection
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.core.content.ContextCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import java.util.Date
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val Bg = Color(0xFF0B0D12)
private val Teal = Color(0xFF5DCAA5)
private val Blue = Color(0xFF85B7EB)
private val Violet = Color(0xFFAFA9EC)
private val Coral = Color(0xFFF0997B)
private val Red = Color(0xFFE5676A)
private val TextDim = Color(0x80FFFFFF)

private const val RINGS = 5
private const val SEGMENTS = 120

@Composable
fun CoreScreen(vm: SahuViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val caption by vm.caption.collectAsStateWithLifecycle()
    val amplitude by vm.amplitude.collectAsStateWithLifecycle()
    val wakeRunning by vm.wakeRunning.collectAsStateWithLifecycle()
    val lastWake by vm.lastWake.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val profile = remember { if (BuildConfig.DEBUG) DeviceProfile.read(context) else null }
    var askPermissions by remember { mutableStateOf(false) }

    CoreContent(
        state, caption, amplitude, profile, wakeRunning, lastWake,
        onMic = {
            when {
                wakeRunning -> WakeService.stop(context)
                hasMicPermission(context) -> WakeService.start(context)
                else -> askPermissions = true
            }
        },
        onDebugCycle = vm::debugCycle,
    )
    if (askPermissions) PermissionScreen(
        onGranted = { askPermissions = false; WakeService.start(context) },
        onDismiss = { askPermissions = false },
    )
}

private fun hasMicPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Explains why before the system dialogs. Notifications are optional; listening needs only the mic. */
@Composable
private fun PermissionScreen(onGranted: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true) onGranted() else denied = true
    }
    BackHandler(onBack = onDismiss)
    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Let Sahu hear you", color = Color.White, fontSize = 26.sp)
            Text(
                "Microphone: Sahu listens for “Hey Sahu” or “Sahana”. Detection runs entirely on this " +
                    "phone. Audio is not recorded, stored, or sent anywhere.",
                color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp,
            )
            Text(
                "Notifications: while Sahu is listening, a notification stays visible with a Stop button. " +
                    "You can turn listening off from there or with the mic button at any time.",
                color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp,
            )
            if (denied) Text(
                "Microphone access was denied. If Android doesn't ask again, allow it in Settings › Permissions.",
                color = Red, fontSize = 14.sp,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    val perms = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    launcher.launch(perms.toTypedArray())
                },
                colors = ButtonDefaults.buttonColors(containerColor = Teal, contentColor = Bg),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (denied) "Try again" else "Allow") }
            if (denied) OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open settings", color = Color.White) }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Not now", color = TextDim) }
        }
    }
}

/** [profile] non-null shows the debug overlay (debug builds only). */
@Composable
fun CoreContent(
    state: SahuState,
    caption: String,
    amplitude: Float,
    profile: DeviceProfile?,
    wakeRunning: Boolean,
    lastWake: WakeDetection?,
    onMic: () -> Unit,
    onDebugCycle: () -> Unit,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding()
    ) {
        val wide = maxWidth >= 600.dp
        // Core scales with the screen: ~78% of width on phones, capped by height and on tablets.
        val coreSize = min(min(maxWidth * 0.78f, maxHeight * 0.5f), 440.dp)
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = if (wide) 40.dp else 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(clockText(), color = Color.White, fontSize = if (wide) 28.sp else 22.sp)
                    Text("${state.label} · on device", color = TextDim, fontSize = 12.sp)
                }
                if (profile != null) DebugPanel(profile, lastWake, onDebugCycle)
            }
            Spacer(Modifier.weight(1f))
            SahuCore(state, amplitude, Modifier.size(coreSize))
            Spacer(Modifier.height(24.dp))
            Text(
                caption,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = if (wide) 20.sp else 16.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 520.dp),
            )
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(if (wide) 64.dp else 40.dp)) {
                IconButton(onClick = {}) {
                    Icon(painterResource(R.drawable.ic_memory), "Memory", tint = TextDim)
                }
                IconButton(onClick = onMic) {
                    Icon(
                        painterResource(R.drawable.ic_mic),
                        if (wakeRunning) "Stop listening for wake word" else "Start listening for wake word",
                        tint = if (wakeRunning) Teal else TextDim,
                    )
                }
                IconButton(onClick = {}) {
                    Icon(Icons.Outlined.Settings, "Settings", tint = TextDim)
                }
            }
        }
    }
}

@Composable
private fun DebugPanel(profile: DeviceProfile, lastWake: WakeDetection?, onDebugCycle: () -> Unit) {
    Column(horizontalAlignment = Alignment.End) {
        val style = Modifier.padding(end = 4.dp)
        listOf(
            "${profile.tier}",
            "%.1f GB · %s".format(profile.totalRamGb, profile.abi),
            "Android ${profile.androidRelease} (${profile.sdkInt})",
            "${profile.manufacturer} ${profile.model}",
            if (lastWake == null) "wake: —"
            else "wake: ${lastWake.keyword} · %tT".format(lastWake.timeMillis),
            // sherpa-onnx doesn't expose a confidence score; show the threshold that fired instead.
            if (lastWake == null) "" else "score n/a · thr ${lastWake.threshold}",
        ).filter { it.isNotEmpty() }.forEach {
            Text(it, color = TextDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1, modifier = style)
        }
        TextButton(onClick = onDebugCycle) {
            Text("cycle state ▸", color = Teal, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun clockText(): String {
    val context = LocalContext.current
    val fmt = remember { DateFormat.getTimeFormat(context) } // respects the user's 12/24h setting
    var text by remember { mutableStateOf(fmt.format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000 - System.currentTimeMillis() % 1000)
            text = fmt.format(Date())
        }
    }
    return text
}

private val SahuState.label: String
    get() = when (this) {
        SahuState.Idle -> "idle"
        SahuState.Listening -> "listening"
        SahuState.Thinking -> "thinking"
        is SahuState.Speaking -> "speaking"
        is SahuState.Error -> "error"
    }

private val SahuState.color: Color
    get() = when (this) {
        SahuState.Idle -> Teal
        SahuState.Listening -> Blue
        SahuState.Thinking -> Violet
        is SahuState.Speaking -> Coral
        is SahuState.Error -> Red
    }

/** The "Sahu Core": 5 distorted concentric rings + center dot, redrawn every frame. */
@Composable
fun SahuCore(state: SahuState, amplitude: Float, modifier: Modifier = Modifier) {
    val color by animateColorAsState(state.color, tween(700), label = "color")
    // Each state's motion has its own weight; cross-fading weights morphs the shape smoothly.
    val idleW by animateFloatAsState(if (state == SahuState.Idle || state is SahuState.Error) 1f else 0f, tween(800), label = "idle")
    val listenW by animateFloatAsState(if (state == SahuState.Listening) 1f else 0f, tween(800), label = "listen")
    val thinkW by animateFloatAsState(if (state == SahuState.Thinking) 1f else 0f, tween(800), label = "think")
    val speakW by animateFloatAsState(if (state is SahuState.Speaking) 1f else 0f, tween(800), label = "speak")
    val amp by animateFloatAsState(amplitude, spring(stiffness = Spring.StiffnessMediumLow), label = "amp")

    var time by remember { mutableFloatStateOf(0f) }
    var spin by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) {
                val dt = (now - last) / 1_000_000_000f
                time += dt
                spin += dt * thinkW * 1.8f // integrate so rotation never jumps when the weight changes
            }
            last = now
        }
    }
    val path = remember { Path() }

    // State reads happen inside the draw lambda, so frames only redraw, never recompose.
    Canvas(modifier) {
        val t = time
        val c = center
        val base = size.minDimension / 2f

        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.16f), Color.Transparent), c, base), base, c)

        // Listening: ripples expanding outward, stronger with louder input.
        if (listenW > 0.01f) for (j in 0 until 3) {
            val p = (t * 0.55f + j / 3f) % 1f
            drawCircle(
                color.copy(alpha = (1f - p) * listenW * (0.15f + 0.5f * amp)),
                radius = base * (0.3f + 0.7f * p),
                center = c,
                style = Stroke(1.dp.toPx()),
            )
        }

        for (i in 0 until RINGS) {
            val r0 = base * (0.3f + 0.14f * i)
            val dir = if (i % 2 == 0) 1f else -1f
            val rot = spin * dir * (1f + 0.35f * i)
            val pulse = abs(sin(t * 7f - i * 0.7f))
            path.reset()
            for (k in 0..SEGMENTS) {
                val a = k * (2f * PI.toFloat() / SEGMENTS)
                var d = 0.02f * sin(3f * a + t * 0.6f + i)                       // always-on organic wobble
                d += idleW * 0.035f * sin(t * 1.2f - i * 0.45f)                  // slow breathing
                d += listenW * amp * 0.11f * sin(5f * a + t * 5f - i * 1.1f)     // amplitude ripples
                d += thinkW * 0.06f * sin(3f * (a + rot) + i)                    // counter-rotating lobes
                d += speakW * pulse * 0.09f * sin(10f * a + t * 12f * dir)       // fast waveform pulses
                val r = r0 * (1f + d)
                val x = c.x + r * cos(a)
                val y = c.y + r * sin(a)
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, color.copy(alpha = 0.95f - i * 0.15f), style = Stroke((2.4f - i * 0.3f).dp.toPx()))
        }

        val dot = 1f + idleW * 0.2f * sin(t * 1.2f) + listenW * amp * 0.6f + speakW * abs(sin(t * 7f)) * 0.5f
        drawCircle(color, radius = base * 0.06f * dot, center = c)
    }
}

private val previewProfile = DeviceProfile(
    totalRamBytes = 8L * 1024 * 1024 * 1024, abi = "arm64-v8a", is64Bit = true,
    androidRelease = "14", sdkInt = 34, manufacturer = "Google", model = "Pixel 8",
)

@Preview(name = "Phone 5in · 360dp", widthDp = 360, heightDp = 640)
@Composable
private fun PreviewPhone() = CoreContent(
    SahuState.Speaking("Hi, I'm Sahu. Running fully on device."), "Hi, I'm Sahu.", 0f, previewProfile,
    wakeRunning = true, lastWake = WakeDetection("HEY_SAHU", listOf("▁HE", "Y", "▁SA", "H", "U"), 0.25f, 0L),
    onMic = {}, onDebugCycle = {},
)

@Preview(name = "Tablet · 600dp", widthDp = 600, heightDp = 960)
@Composable
private fun PreviewTablet() = CoreContent(
    SahuState.Thinking, "What's on my calendar today?", 0f, previewProfile,
    wakeRunning = false, lastWake = null, onMic = {}, onDebugCycle = {},
)