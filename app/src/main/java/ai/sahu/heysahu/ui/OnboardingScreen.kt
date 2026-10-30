package ai.sahu.heysahu.ui

import ai.sahu.heysahu.BuildConfig
import ai.sahu.heysahu.core.OnboardingDraftStore
import ai.sahu.heysahu.core.WakeDemoController
import ai.sahu.heysahu.core.SetupPermissions
import ai.sahu.heysahu.core.OfflineSetup
import ai.sahu.heysahu.core.offlineSetup
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import kotlinx.coroutines.CancellationException
import ai.sahu.heysahu.core.BatteryHelper
import ai.sahu.heysahu.core.BrainTier
import ai.sahu.heysahu.core.DeviceProfile
import ai.sahu.heysahu.core.Mood
import ai.sahu.heysahu.core.SahuBus
import ai.sahu.heysahu.core.SahuPrefs
import ai.sahu.heysahu.core.SahuState
import ai.sahu.heysahu.memory.FactSource
import ai.sahu.heysahu.memory.MemoryStore
import ai.sahu.heysahu.models.ModelCatalog
import ai.sahu.heysahu.models.ModelManager
import ai.sahu.heysahu.service.WakeService
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch

private const val STEPS = 6

/** First launch only. Every step explains why; nothing is saved or switched on without the user's action. */
@Composable
fun OnboardingScreen(onDone: () -> Unit, demoController: WakeDemoController? = null) {
    val context = LocalContext.current
    val drafts = remember { OnboardingDraftStore(context) }
    var draft by remember { mutableStateOf(drafts.load()) }
    val scope = rememberCoroutineScope()
    var permissions by remember { mutableStateOf(SetupPermissions.read(context)) }
    val demo = demoController ?: remember(context) {
        WakeDemoController({ WakeService.setWake(context, it) }, { SahuBus.wakeDemo.value = it })
    }
    LaunchedEffect(draft.step) { ai.sahu.heysahu.core.CrashJournal.mark("onboarding step=${draft.step + 1}") }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var showCloudSetup by rememberSaveable { mutableStateOf(false) }
    fun update(d: ai.sahu.heysahu.core.OnboardingDraft) { draft = d; drafts.save(d) }
    SideEffect { demo.configure(permissions.microphone, draft.step == 4, draft.keepWake) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val currentDraft by androidx.compose.runtime.rememberUpdatedState(draft)
    DisposableEffect(context, lifecycleOwner, demo) {
        fun refreshOnResume() {
            permissions = SetupPermissions.read(context)
            demo.configure(permissions.microphone, currentDraft.step == 4, currentDraft.keepWake)
            demo.foreground(true)
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> refreshOnResume()
                Lifecycle.Event.ON_STOP -> demo.foreground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) refreshOnResume()
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); demo.dispose() }
    }

    fun finish() {
        if (saving || draft.nameError != null) return
        saving = true
        scope.launch {
            try {
                if (draft.rememberName) {
                    val fact = "your name is ${draft.name.trim()}"
                    val store = MemoryStore.get(context)
                    if (store.recent(100).none { it.text.equals(fact, ignoreCase = true) }) store.remember(fact, FactSource.USER_ASKED)
                }
                demo.complete(permissions.microphone, draft.keepWake)
                drafts.clear()
                SahuPrefs.get(context).setOnboardingDone(true)
                onDone()
            } catch (c: CancellationException) { throw c }
            catch (_: Exception) { saveError = "Setup could not be saved. Please try again." }
            finally { saving = false }
        }
    }

    if (showCloudSetup) { SettingsScreen(onClose = { showCloudSetup = false }); return }
    BackHandler(enabled = draft.step > 0 && !saving) { update(draft.back()) }
    Column(
        Modifier.fillMaxSize().background(Bg).systemBarsPadding().imePadding().padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Step ${draft.step + 1} of $STEPS", color = TextDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (draft.canSkip) TextButton(enabled = !saving && draft.nameError == null, onClick = ::finish) { Text("Skip setup", color = TextSecondary) }
        }
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (draft.step) {
                0 -> MeetStep()
                1 -> {
                    NameStep(draft.name, { update(draft.copy(name = it.take(120))) }, draft.rememberName) { update(draft.copy(rememberName = it)) }
                    draft.nameError?.let { Text(it, color = Red, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                }
                2 -> PermissionsStep(permissions) { permissions = SetupPermissions.read(context) }
                3 -> BrainStep(onCloudSetup = { showCloudSetup = true })
                4 -> WakeDemoStep(draft.keepWake, { update(draft.copy(keepWake = it)) }, permissions.microphone, demo)
                else -> BatteryStep()
            }
            if (draft.step >= 4) DebugOnboardingDiagnostics()
            saveError?.let { Text(it, color = Red) }
        }
        BoxWithConstraints(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(top = 12.dp)) {
            // Stack at narrow widths / large font scales, retaining equal-width controls otherwise.
            val stacked = maxWidth < 280.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.6f
            val button: @Composable (Boolean, Modifier) -> Unit = { back, modifier ->
                if (back) OutlinedButton(enabled = !saving, onClick = { update(draft.back()) }, modifier = modifier.heightIn(min = 48.dp)) { Text("Back", color = TextPrimary) }
                else Button(
                    enabled = !saving && (draft.step != 1 || draft.nameError == null),
                    onClick = { if (draft.step == 5) finish() else update(draft.next()) },
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg),
                    modifier = modifier.heightIn(min = 48.dp),
                ) { Text(if (saving) "Saving…" else if (draft.step == 5) "Finish" else "Next") }
            }
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (draft.step > 0) button(true, Modifier.fillMaxWidth())
                button(false, Modifier.fillMaxWidth())
            } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (draft.step > 0) button(true, Modifier.weight(1f))
                button(false, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, color = TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Body(text: String) = Text(text, color = TextSecondary, fontSize = 16.sp)

@Composable
private fun MeetStep() {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        SahuRobot(SahuState.Idle, 0f, 0L, null, mood = Mood.HAPPY, modifier = Modifier.size(220.dp))
    }
    Title("Hi, I'm Sahana — Sahu for short.")
    Body("I'm a voice companion that lives on your phone. I can chat, remember things you ask me to, and help with alarms, timers, calls and your day.")
    Body("Your voice is processed on this phone. Audio is not sent anywhere unless you turn on Google online speech in Settings; a cloud brain, when used, gets only text.")
}

@Composable
private fun NameStep(name: String, onName: (String) -> Unit, consent: Boolean, onConsent: (Boolean) -> Unit) {
    Title("What should I call you?")
    OutlinedTextField(
        value = name, onValueChange = onName, singleLine = true, label = { Text("Your name") },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Cyan, unfocusedBorderColor = CardOutline, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
            focusedLabelColor = Cyan, unfocusedLabelColor = TextDim, cursorColor = Cyan,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = consent, role = Role.Checkbox, onValueChange = onConsent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = consent, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = Cyan, checkmarkColor = Bg))
        Spacer(Modifier.width(8.dp))
        Text("Remember my name", color = TextPrimary, fontSize = 15.sp)
    }
    Body("Only if you tick this. It's saved on this phone as a memory you can see, edit or delete in the You tab. You can also skip this.")
}

@Composable
private fun PermissionsStep(status: SetupPermissions, refresh: () -> Unit) {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { asked = true; refresh() }
    Title("Let me hear you")
    PermissionRow("Microphone", "So I can hear “Hey Sahu” and what you say. Audio is processed on this phone and not stored.", status.microphone)
    PermissionRow("Notifications", "Shows when I'm listening, with a Stop button. Optional.", status.notifications)
    Body("Tip: for the best accuracy, download English (India) offline speech in Settings › Speech.")
    val missing = buildList {
        if (!status.microphone) add(Manifest.permission.RECORD_AUDIO)
        if (!status.notifications && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
    }
    if (missing.isNotEmpty()) Button(
        onClick = { launcher.launch(missing.toTypedArray()) },
        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(if (asked) "Try permissions again" else "Allow permissions") }
    if (!status.microphone || !status.notifications) {
        OutlinedButton(onClick = {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Open app settings", color = TextPrimary) }
        Body("You can continue without these permissions. Allow microphone access before testing wake words. Notifications may also be blocked in Android's notification or channel settings.")
    }
}

@Composable
private fun PermissionRow(title: String, why: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Cyan else CardOutline))
        Spacer(Modifier.width(12.dp))
        Column {
            Text("$title · ${if (ok) "allowed" else "not allowed"}", color = TextPrimary, fontSize = 16.sp)
            Text(why, color = TextDim, fontSize = 13.sp)
        }
    }
}

@Composable
private fun BrainStep(onCloudSetup: () -> Unit) {
    val context = LocalContext.current
    val profile = remember { DeviceProfile.read(context) }
    val revision by ModelManager.revision.collectAsState()
    val installed by androidx.compose.runtime.produceState(false, revision) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ModelManager.isInstalled(context, ModelCatalog.GEMMA) }
    }
    val setup = offlineSetup(profile.tier, installed, ModelCatalog.isConfigured(ModelCatalog.GEMMA))
    BrainSetupContent(setup, onCloudSetup)
    val settings = remember { ai.sahu.heysahu.brain.CloudSettings.get(context) }
    val cloud by settings.state.collectAsState()
    val configured = remember(cloud) { ai.sahu.heysahu.brain.CloudProvider.entries.filter { settings.config(it) != null } }
    if (configured.isNotEmpty()) Body("Cloud settings saved: ${configured.joinToString { it.source.label }}. A network connection is required; the provider connection is checked when you chat.")
}

@Composable
internal fun BrainSetupContent(setup: OfflineSetup, onCloudSetup: () -> Unit = {}) {
    Title("My brain")
    when (setup) {
        OfflineSetup.INSTALLED -> Body("Offline Gemma is installed. This phone meets the hardware requirements; model compatibility is checked when it starts.")
        OfflineSetup.DOWNLOADABLE -> {
            Body("This phone meets the hardware requirements for offline Gemma. Download the model (about 2.6 GB) to enable it.")
            Section("Offline brain") { ModelRow(ModelCatalog.GEMMA) }
            Body("Downloads use Wi-Fi by default and continue in the background.")
        }
        OfflineSetup.UNAVAILABLE -> {
            Body("Offline Gemma is unavailable in this build. Your phone meets the hardware requirements, but no verified model download has been configured.")
            Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Offline download unavailable") }
            Body("Continue with phone actions, or add a cloud provider in Settings › Brain after setup. You can enable offline Gemma when a supported model becomes available.")
        }
        OfflineSetup.UNSUPPORTED -> Body(
            if (BuildConfig.SAHU_CLOUD_URL.isNotBlank()) "This phone does not meet the requirements for offline Gemma, so chat uses the free Sahu Cloud brain, with a daily limit. You can change it in Settings › Brain."
            else "This phone does not meet the requirements for offline Gemma. For chatting, configure OpenRouter or your own Sahu Cloud server in Settings › Brain after setup."
        )
    }
    OutlinedButton(onClick = onCloudSetup, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Set up cloud provider", color = TextPrimary) }
    Body("When using the cloud brain, your typed/spoken text (not audio) is sent to Sahu Cloud and OpenRouter to get a reply. Alarms, timers and other phone actions work without a chat model.")
}

@Composable
private fun WakeDemoStep(keepOn: Boolean, onKeepOn: (Boolean) -> Unit, micOk: Boolean, demo: WakeDemoController) {
    val ready by SahuBus.wakeReady.collectAsState()
    val level by SahuBus.amplitude.collectAsState()
    val lastWake by SahuBus.lastWake.collectAsState()
    val pipelineState by SahuBus.state.collectAsState()
    var startedAt by remember { mutableLongStateOf(Long.MAX_VALUE) }
    val heard = lastWake?.takeIf { it.timeMillis >= startedAt }
    LaunchedEffect(pipelineState) {
        if (pipelineState is SahuState.Error && demo.testing) demo.failed((pipelineState as SahuState.Error).msg)
    }
    LaunchedEffect(demo.activeTest, ready) {
        if (demo.activeTest && !ready) {
            kotlinx.coroutines.delay(15_000)
            if (demo.activeTest && !SahuBus.wakeReady.value) demo.failed("Listening did not start. Check microphone access, close other microphone apps, and try again.")
        }
    }
    Title("Try it: say “Hey Sahu”")
    val active = micOk && ready && demo.activeTest
    val measured = ai.sahu.heysahu.core.demoMicLevel(active, level)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        SahuRobot(if (active && heard == null) SahuState.Listening else SahuState.Idle, measured, 0L, null,
            mood = if (heard != null) Mood.EXCITED else Mood.NEUTRAL, modifier = Modifier.size(180.dp))
    }
    Text(when {
        !micOk -> "Microphone not allowed. Go Back to enable access."
        demo.error != null -> demo.error!!
        heard != null -> "Heard you! ✓ (${heard.keyword.replace('_', ' ').lowercase()})"
        active -> "Listening… say Hey Sahu or Sahana at a normal volume."
        demo.testing -> "Starting microphone and wake-word engine…"
        else -> "Tap Start test to use the microphone. Nothing is recorded or sent."
    }, color = if (demo.error != null) Red else TextPrimary, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    Button(enabled = micOk, onClick = {
        if (demo.testing) demo.test(false) else { startedAt = System.currentTimeMillis(); demo.test(true) }
    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg)) {
        Text(if (demo.testing) "Stop test" else "Start test")
    }
    LinearProgressIndicator(progress = { measured }, color = Cyan, trackColor = CardOutline,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Microphone level ${(measured * 100).toInt()} percent" })
    Text(if (active) "Live microphone level" else "Microphone level · test stopped", color = TextDim, fontSize = 12.sp)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = keepOn, enabled = micOk || keepOn, role = Role.Checkbox, onValueChange = onKeepOn), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = keepOn, enabled = micOk || keepOn, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = Cyan, checkmarkColor = Bg))
        Spacer(Modifier.width(8.dp))
        Text("Keep listening for “Hey Sahu” after setup", color = TextPrimary, fontSize = 15.sp)
    }
    Body("Optional: wake listening starts after you finish or skip setup if this is on. It uses the microphone in the background. Until then, only Start test uses the microphone.")
}

@Composable
private fun BatteryStep() {
    val context = LocalContext.current
    val oem = remember { BatteryHelper.oemFor(Build.MANUFACTURER, Build.BRAND) }
    var unrestricted by remember { mutableStateOf(BatteryHelper.isUnrestricted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { unrestricted = BatteryHelper.isUnrestricted(context) }
    Title("Keep me awake")
    Body("On ${oem.label}, Android may stop apps in the background, and then “Hey Sahu” stops working. To prevent that:")
    BatteryHelper.steps(oem).forEachIndexed { i, s -> Text("${i + 1}. $s", color = TextPrimary, fontSize = 15.sp) }
    Button(
        onClick = { BatteryHelper.open(context, oem) },
        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text("Open battery settings") }
    Text(
        if (unrestricted) "Battery optimisation is off for HeySahu ✓" else "Battery optimisation is still on for HeySahu.",
        color = if (unrestricted) Cyan else TextDim, fontSize = 14.sp,
    )
    Body("You only need this if you use the wake word. You can come back to it from Android Settings.")
}
