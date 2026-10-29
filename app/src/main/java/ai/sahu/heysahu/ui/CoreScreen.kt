package ai.sahu.heysahu.ui

import ai.sahu.heysahu.BuildConfig
import ai.sahu.heysahu.R
import ai.sahu.heysahu.brain.BrainHelp
import ai.sahu.heysahu.core.Mood
import ai.sahu.heysahu.core.Moods
import ai.sahu.heysahu.core.SahuPrefs
import ai.sahu.heysahu.core.TestLog
import ai.sahu.heysahu.safety.Helpline
import ai.sahu.heysahu.tools.ConfirmCard
import ai.sahu.heysahu.voice.Greeter
import androidx.compose.runtime.produceState
import java.time.LocalTime
import kotlinx.coroutines.delay
import android.content.ClipData
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch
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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

enum class Tab { Home, Chats, You }

private enum class Screen { INTRO, ONBOARDING, HOME }

/** Process-wide: the intro plays once per cold start, not when the activity is recreated or resumed. */
private var introShown = false

private val SahuColors = darkColorScheme(primary = Cyan, background = Bg, surface = CardBg, onSurface = TextPrimary)

/** App theme: dark colours + Nunito everywhere. */
@Composable
fun SahuTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = SahuColors, typography = SahuTypography, content = content)

@Composable
fun CoreScreen(vm: SahuViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val caption by vm.caption.collectAsStateWithLifecycle()
    val amplitude by vm.amplitude.collectAsStateWithLifecycle()
    val wakeRunning by vm.wakeRunning.collectAsStateWithLifecycle()
    val lastWake by vm.lastWake.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val wordPulse by vm.wordPulse.collectAsStateWithLifecycle()
    val speakLevel by vm.speakLevel.collectAsStateWithLifecycle()
    val ttsName by vm.ttsName.collectAsStateWithLifecycle()
    val confirmCard by vm.confirmCard.collectAsStateWithLifecycle()
    val replySource by vm.replySource.collectAsStateWithLifecycle()
    val mood by vm.mood.collectAsStateWithLifecycle()
    val crisisHelpline by vm.crisisHelpline.collectAsStateWithLifecycle()
    val now by produceState(LocalTime.now()) {
        while (true) {
            delay(60_000)
            value = LocalTime.now()
        }
    }
    val scope = rememberCoroutineScope()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val permissionAsk by vm.permissionAsk.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val userPrefs by remember { SahuPrefs.get(context) }.state.collectAsStateWithLifecycle()
    val profile = remember { if (BuildConfig.DEBUG) DeviceProfile.read(context) else null }
    // What to do once the mic permission is granted; non-null shows the permission screen.
    var pendingMicAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val withMic = { action: () -> Unit -> if (hasMicPermission(context)) action() else pendingMicAction = action }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var showIntro by remember { mutableStateOf(!introShown) }
    val reduceMotion = rememberReduceMotion()

    SahuTheme {
        // Intro (cold start) → onboarding (first launch only) → Home.
        val screen = when {
            showIntro -> Screen.INTRO
            !userPrefs.onboardingDone -> Screen.ONBOARDING
            else -> Screen.HOME
        }
        Crossfade(screen, animationSpec = if (reduceMotion) snap() else tween(250), label = "screen") { s ->
            when (s) {
                Screen.INTRO -> {
                    IntroScreen(onDone = {
                        // Greet once per cold start, but not over the first-launch onboarding.
                        if (!introShown && userPrefs.onboardingDone) scope.launch { Greeter.greet(context) }
                        introShown = true
                        showIntro = false
                    })
                    return@Crossfade
                }
                Screen.ONBOARDING -> {
                    OnboardingScreen(onDone = { scope.launch { Greeter.greet(context) } })
                    return@Crossfade
                }
                Screen.HOME -> Unit
            }
            CoreContent(
            state, caption, amplitude, profile, wakeRunning, lastWake, notice, wordPulse, speakLevel, ttsName, tab,
            confirmCard = confirmCard,
            replySource = replySource,
            onSettings = { showSettings = true },
            mood = if (state == SahuState.Idle) Moods.effective(mood, now) else mood,
            onPlanDay = { withMic { WakeService.inject(context, "plan my day") } },
            onLetsTalk = { withMic { WakeService.startConversation(context) } },
            crisisHelpline = crisisHelpline,
            onCloseCrisis = vm::dismissCrisisCard,
            onConfirm = { yes -> WakeService.answer(context, yes) },
            onTab = { tab = it },
            onTalk = { withMic { WakeService.talk(context) } },
            onToggleWake = {
                if (wakeRunning) WakeService.setWake(context, false) else withMic { WakeService.setWake(context, true) }
            },
            onDebugCycle = vm::debugCycle,
            )
        }
        if (screen != Screen.HOME) return@SahuTheme
        val brainHelp by vm.brainHelp.collectAsStateWithLifecycle()
        brainHelp?.let { BrainHelpDialog(it, onDismiss = vm::dismissBrainHelp) }
        permissionAsk?.let { PermissionAskDialog(it, onDone = vm::dismissPermissionAsk) }
        if (showSettings) SettingsScreen(onClose = { showSettings = false })
        pendingMicAction?.let { action ->
            PermissionScreen(
                onGranted = { pendingMicAction = null; action() },
                onDismiss = { pendingMicAction = null },
            )
        }
    }
}

@Composable
private fun BrainHelpDialog(help: BrainHelp, onDismiss: () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text(help.title, color = TextPrimary) },
        text = {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(help.body, color = TextSecondary, fontSize = 14.sp)
                    help.command?.let {
                        Text(
                            it, color = Cyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Bg).padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            help.command?.let { cmd ->
                TextButton(onClick = {
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("adb command", cmd))) }
                }) { Text("Copy command", color = Cyan) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("OK", color = TextSecondary) } },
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
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg),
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

/** [profile] non-null shows the debug menu (debug builds only). */
@Composable
fun CoreContent(
    state: SahuState,
    caption: String,
    amplitude: Float,
    profile: DeviceProfile?,
    wakeRunning: Boolean,
    lastWake: WakeDetection?,
    notice: String?,
    wordPulse: Long,
    speakLevel: Float?,
    ttsName: String,
    tab: Tab,
    onTab: (Tab) -> Unit,
    onTalk: () -> Unit,
    confirmCard: ConfirmCard? = null,
    onConfirm: (Boolean) -> Unit = {},
    replySource: String = "on device",
    onSettings: () -> Unit = {},
    mood: Mood = Mood.NEUTRAL,
    onPlanDay: () -> Unit = {},
    onLetsTalk: () -> Unit = {},
    crisisHelpline: Helpline? = null,
    onCloseCrisis: () -> Unit = {},
    onToggleWake: () -> Unit,
    onDebugCycle: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.weight(1f).statusBarsPadding()) {
            TopBar(profile, lastWake, ttsName, onDebugCycle, onSettings)
            when (tab) {
                Tab.Home -> Box(Modifier.weight(1f)) {
                    HomeContent(
                        state, caption, amplitude, wakeRunning, notice, wordPulse, speakLevel, replySource, onTalk, onToggleWake,
                        mood, onPlanDay, onLetsTalk,
                    )
                    // Over the cards + mic row; the robot stays visible above it. Crisis support takes priority.
                    val overlay = Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp)
                    when {
                        crisisHelpline != null -> CrisisCardView(crisisHelpline, onCloseCrisis, overlay)
                        confirmCard != null -> ConfirmCardView(confirmCard, onConfirm, overlay)
                    }
                }
                Tab.Chats -> ChatsScreen()
                Tab.You -> MemoryScreen()
            }
        }
        BottomNav(tab, onTab)
    }
}

@Composable
private fun TopBar(profile: DeviceProfile?, lastWake: WakeDetection?, ttsName: String, onDebugCycle: () -> Unit, onSettings: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp)) {
        Text(
            buildAnnotatedString {
                append("Hey")
                withStyle(SpanStyle(color = Cyan)) { append("Sahu") }
            },
            color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.Center),
        )
        if (profile != null) DebugMenu(profile, lastWake, ttsName, onDebugCycle, Modifier.align(Alignment.CenterStart))
        IconButton(onClick = onSettings, modifier = Modifier.align(Alignment.CenterEnd)) {
            Icon(Icons.Outlined.Settings, "Settings", tint = TextSecondary, modifier = Modifier.size(22.dp))
        }
    }
}

/** Debug builds only; collapsed so it doesn't cover the design. */
@Composable
private fun DebugMenu(profile: DeviceProfile, lastWake: WakeDetection?, ttsName: String, onDebugCycle: () -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { open = true }) {
            Text("dbg", color = TextDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = CardBg) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                listOf(
                    "${profile.tier}",
                    "%.1f GB · %s".format(profile.totalRamGb, profile.abi),
                    "Android ${profile.androidRelease} (${profile.sdkInt})",
                    "${profile.manufacturer} ${profile.model}",
                    if (lastWake == null) "wake: —" else "wake: ${lastWake.keyword} · %tT".format(lastWake.timeMillis),
                    // sherpa-onnx doesn't expose a confidence score; show the threshold that fired instead.
                    if (lastWake == null) "" else "score n/a · thr ${lastWake.threshold}",
                    "tts: $ttsName",
                ).filter { it.isNotEmpty() }.forEach {
                    Text(it, color = TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
                }
                TextButton(onClick = onDebugCycle) {
                    Text("cycle state ▸", color = Cyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                TextButton(onClick = {
                    open = false
                    scope.launch { runCatching { TestLog.share(context) } }
                }) {
                    Text("Share test log ▸", color = Cyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun BottomNav(tab: Tab, onTab: (Tab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(NavBg)
            .drawBehind { drawLine(CardOutline, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
            .navigationBarsPadding()
            .heightIn(min = 64.dp),
    ) {
        Tab.entries.forEach { t ->
            val selected = t == tab
            val tint = if (selected) Cyan else TextDim
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .selectable(selected = selected, role = Role.Tab, onClick = { onTab(t) }),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(t.icon(selected), null, tint = tint, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(3.dp))
                Text(t.name, color = tint, fontSize = 11.sp)
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .width(22.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (selected) Cyan else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun Tab.icon(selected: Boolean): Painter = when (this) {
    Tab.Home -> rememberVectorPainter(if (selected) Icons.Filled.Home else Icons.Outlined.Home)
    Tab.Chats -> painterResource(R.drawable.ic_chat)
    Tab.You -> rememberVectorPainter(Icons.Outlined.Person)
}

private val previewProfile = DeviceProfile(
    totalRamBytes = 8L * 1024 * 1024 * 1024, abi = "arm64-v8a", is64Bit = true,
    androidRelease = "14", sdkInt = 34, manufacturer = "Google", model = "Pixel 8",
)

@Composable
private fun HomePreview(state: SahuState, caption: String = "") = SahuTheme {
    CoreContent(
        state, caption, 0f, previewProfile, wakeRunning = false, lastWake = null, notice = null, wordPulse = 0L,
        speakLevel = null, ttsName = "Kokoro af_heart",
        tab = Tab.Home, onTab = {}, onTalk = {}, onToggleWake = {}, onDebugCycle = {},
    )
}

@Preview(name = "Phone 5in · 360dp", widthDp = 360, heightDp = 640)
@Composable
private fun PreviewPhone() = HomePreview(SahuState.Idle)

@Preview(name = "Phone 6.8in · 412dp", widthDp = 412, heightDp = 915)
@Composable
private fun PreviewLargePhone() = HomePreview(SahuState.Listening, "Set a timer for ten minutes")

@Preview(name = "Tablet · 600dp", widthDp = 600, heightDp = 960)
@Composable
private fun PreviewTablet() = HomePreview(SahuState.Thinking, "What’s on my calendar today?")
