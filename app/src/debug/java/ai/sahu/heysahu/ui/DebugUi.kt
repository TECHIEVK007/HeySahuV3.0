package ai.sahu.heysahu.ui

import ai.sahu.heysahu.brain.BrainHelp
import ai.sahu.heysahu.core.DeviceProfile
import ai.sahu.heysahu.core.TestLog
import ai.sahu.heysahu.wake.WakeDetection
import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Debug builds only; collapsed so it doesn't cover the design. */
@Composable
internal fun DebugMenu(profile: DeviceProfile, lastWake: WakeDetection?, ttsName: String, onDebugCycle: () -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val sttName by ai.sahu.heysahu.core.SahuBus.sttName.collectAsState()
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
                    "stt: $sttName",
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
internal fun DebugBrainCommand(help: BrainHelp) {
    help.command?.let {
        Text(it, color = Cyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Bg).padding(10.dp))
    }
}

@Composable
internal fun DebugCopyCommand(help: BrainHelp) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    help.command?.let { cmd ->
        TextButton(onClick = {
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("adb command", cmd))) }
        }) { Text("Copy command", color = Cyan) }
    }
}


@Composable
internal fun DebugOnboardingDiagnostics() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    TextButton(onClick = { scope.launch {
        try { TestLog.share(context) }
        catch (c: kotlinx.coroutines.CancellationException) { throw c }
        catch (_: Exception) { ai.sahu.heysahu.core.SahuBus.notice.value = "Could not open diagnostic sharing" }
    } }) { Text("Share diagnostic log", color = Cyan) }
}
