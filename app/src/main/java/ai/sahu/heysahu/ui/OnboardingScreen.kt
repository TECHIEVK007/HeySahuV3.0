package ai.sahu.heysahu.ui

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
import androidx.compose.runtime.mutableIntStateOf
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
/** Steps 0–2 (meet, name, permissions) are always shown; "Skip setup" appears from step 3. */
private const val FIRST_SKIPPABLE = 3

/** First launch only. Every step explains why; nothing is saved or switched on without the user's action. */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    var rememberName by rememberSaveable { mutableStateOf(false) }
    var keepWake by rememberSaveable { mutableStateOf(false) }

    fun finish() {
        scope.launch {
            if (rememberName && name.isNotBlank()) {
                val fact = "your name is ${name.trim()}"
                val store = MemoryStore.get(context)
                if (store.search(name, 5).none { it.text.equals(fact, ignoreCase = true) }) {
                    store.remember(fact, FactSource.USER_ASKED)
                }
            }
            SahuBus.wakeDemo.value = false
            SahuPrefs.get(context).setOnboardingDone(true)
            onDone()
        }
    }

    fun next() {
        if (step == STEPS - 1) finish() else step++
    }

    BackHandler(enabled = step > 0) { step-- }
    Column(
        Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Step ${step + 1} of $STEPS", color = TextDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (step >= FIRST_SKIPPABLE) TextButton(onClick = ::finish) { Text("Skip setup", color = TextSecondary) }
        }
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (step) {
                0 -> MeetStep()
                1 -> NameStep(name, { name = it }, rememberName) { rememberName = it }
                2 -> PermissionsStep()
                3 -> BrainStep()
                4 -> WakeDemoStep(keepWake) { keepWake = it }
                else -> BatteryStep()
            }
        }
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step > 0) OutlinedButton(onClick = { step-- }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Back", color = TextPrimary) }
            Button(
                onClick = ::next,
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(if (step == STEPS - 1) "Finish" else "Next") }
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
    Body("Your voice is processed on this phone. Nothing is sent anywhere unless you set up a cloud brain later, and then only text.")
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
private fun PermissionsStep() {
    val context = LocalContext.current
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var tick by remember { mutableIntStateOf(0) }
    val mic = remember(tick) { granted(Manifest.permission.RECORD_AUDIO) }
    val notif = remember(tick) { Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        tick++
    }
    Title("Let me hear you")
    PermissionRow("Microphone", "So I can hear “Hey Sahu” and what you say. Audio is processed on this phone and not recorded.", mic)
    PermissionRow("Notifications", "Shows when I'm listening, with a Stop button. Optional.", notif)
    if (!mic || !notif) {
        Button(
            onClick = {
                launcher.launch(buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                }.toTypedArray())
            },
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Allow") }
    }
    if (asked && !mic) Text("Without the microphone I can't hear you. You can allow it later from the mic button or in Android Settings.", color = Red, fontSize = 14.sp)
}

@Composable
private fun PermissionRow(title: String, why: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Cyan else CardOutline))
        Spacer(Modifier.width(12.dp))
        Column {
            Text("$title${if (ok) " · allowed" else ""}", color = TextPrimary, fontSize = 16.sp)
            Text(why, color = TextDim, fontSize = 13.sp)
        }
    }
}

@Composable
private fun BrainStep() {
    val context = LocalContext.current
    val profile = remember { DeviceProfile.read(context) }
    Title("My brain")
    Text("This phone: ${"%.1f".format(profile.totalRamGb)} GB RAM · ${profile.abi} · tier ${profile.tier}", color = TextDim, fontSize = 13.sp)
    if (profile.tier == BrainTier.FULL_LOCAL) {
        Body("This phone can run my brain fully offline (Gemma, about 2.6 GB). Nothing you say leaves the phone.")
        Section("Offline brain") { ModelRow(ModelCatalog.GEMMA) }
        Body("Downloads use Wi-Fi by default and continue in the background. You can also set up a cloud brain later in Settings.")
    } else {
        Body("This phone doesn't have enough memory for my offline brain, so for chatting I'll use a cloud brain: free OpenRouter models, or your own Sahu Cloud server.")
        Body("Set it up any time in Settings › Brain. Alarms, timers, calls and other phone actions always work offline.")
    }
}

@Composable
private fun WakeDemoStep(keepOn: Boolean, onKeepOn: (Boolean) -> Unit) {
    val context = LocalContext.current
    val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val running by SahuBus.wakeRunning.collectAsState()
    val level by SahuBus.amplitude.collectAsState()
    val lastWake by SahuBus.lastWake.collectAsState()
    val startedAt = remember { System.currentTimeMillis() }
    val heard = lastWake?.takeIf { it.timeMillis >= startedAt }
    val keepOnState = rememberUpdatedKeep(keepOn)
    val wasOn = remember { SahuBus.wakeRunning.value }

    if (micOk) {
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
            SahuBus.wakeDemo.value = false
            if (!wasOn && !keepOnState.value) WakeService.setWake(context, false)
        }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            SahuBus.wakeDemo.value = true
            if (!SahuBus.wakeRunning.value) WakeService.setWake(context, true)
        }
        DisposableEffect(Unit) {
            SahuBus.wakeDemo.value = true
            if (!wasOn) WakeService.setWake(context, true)
            onDispose {
                SahuBus.wakeDemo.value = false
                if (!wasOn && !keepOnState.value) WakeService.setWake(context, false)
            }
        }
    }

    Title("Try it: say “Hey Sahu”")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        SahuRobot(
            if (heard != null) SahuState.Idle else SahuState.Listening, level, 0L, null,
            mood = if (heard != null) Mood.EXCITED else Mood.NEUTRAL, modifier = Modifier.size(180.dp),
        )
    }
    when {
        !micOk -> Body("Allow the microphone (previous step) to try the wake word.")
        heard != null -> Text("Heard you! ✓  (${heard.keyword.replace('_', ' ').lowercase()})", color = Cyan, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        running -> Body("Listening… say “Hey Sahu” or “Sahana” at a normal volume.")
        else -> Body("Getting ready…")
    }
    if (micOk) {
        LinearProgressIndicator(progress = { level }, color = Cyan, trackColor = CardOutline, modifier = Modifier.fillMaxWidth())
        Text("Mic level", color = TextDim, fontSize = 12.sp)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = keepOn, role = Role.Checkbox, onValueChange = onKeepOn),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = keepOn, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = Cyan, checkmarkColor = Bg))
            Spacer(Modifier.width(8.dp))
            Text("Keep listening for “Hey Sahu” after setup", color = TextPrimary, fontSize = 15.sp)
        }
    }
}

@Composable
private fun rememberUpdatedKeep(v: Boolean) = remember { mutableStateOf(v) }.also { it.value = v }

@Composable
private fun BatteryStep() {
    val context = LocalContext.current
    val oem = remember { BatteryHelper.oemFor(Build.MANUFACTURER, Build.BRAND) }
    var unrestricted by remember { mutableStateOf(BatteryHelper.isUnrestricted(context)) }
    var opened by remember { mutableLongStateOf(0L) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { unrestricted = BatteryHelper.isUnrestricted(context) }
    Title("Keep me awake")
    Body("On ${oem.label}, Android may stop apps in the background, and then “Hey Sahu” stops working. To prevent that:")
    BatteryHelper.steps(oem).forEachIndexed { i, s -> Text("${i + 1}. $s", color = TextPrimary, fontSize = 15.sp) }
    Button(
        onClick = { if (BatteryHelper.open(context, oem)) opened = System.currentTimeMillis() },
        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text("Open battery settings") }
    Text(
        if (unrestricted) "Battery optimisation is off for HeySahu ✓" else "Battery optimisation is still on for HeySahu.",
        color = if (unrestricted) Cyan else TextDim, fontSize = 14.sp,
    )
    Body("You only need this if you use the wake word. You can come back to it from Android Settings.")
}
