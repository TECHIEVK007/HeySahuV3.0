package ai.sahu.heysahu.ui

import ai.sahu.heysahu.BuildConfig
import ai.sahu.heysahu.core.SahuBus
import ai.sahu.heysahu.core.SahuPrefs
import ai.sahu.heysahu.core.SpeechEngine
import ai.sahu.heysahu.core.VoiceEngine
import ai.sahu.heysahu.voice.AndroidSttEngine
import ai.sahu.heysahu.memory.DataReset
import ai.sahu.heysahu.memory.MemoryStore
import ai.sahu.heysahu.models.ModelCatalog
import ai.sahu.heysahu.models.ModelDownloadWorker
import ai.sahu.heysahu.models.ModelManager
import ai.sahu.heysahu.service.WakeService
import ai.sahu.heysahu.voice.VoiceConfig
import ai.sahu.heysahu.voice.VoiceModels
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.StatFs
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.work.WorkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun SwitchRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) TextPrimary else TextDim, fontSize = 15.sp)
            Text(subtitle, color = TextDim, fontSize = 12.sp)
        }
        Switch(
            checked = checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = Cyan, checkedThumbColor = Bg),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoiceSection() {
    val context = LocalContext.current
    val prefs = remember { SahuPrefs.get(context) }
    val p by prefs.state.collectAsState()
    val ttsName by SahuBus.ttsName.collectAsState()
    val revision by ModelManager.revision.collectAsState()
    Section("Voice") {
        val kokoro = remember(revision) { ModelManager.isInstalled(context, ModelCatalog.KOKORO) }
        val piper = remember(revision) { ModelManager.isInstalled(context, ModelCatalog.PIPER) }
        val engines = listOf(VoiceEngine.AUTO to "Auto", VoiceEngine.KOKORO to "Kokoro", VoiceEngine.PIPER to "Piper", VoiceEngine.SYSTEM to "System")
        ChoiceList(engines, p.voiceEngine) { e ->
            prefs.setVoiceEngine(e)
            VoiceModels.resetTts()
        }
        Text(
            "Installed: ${listOfNotNull("Kokoro".takeIf { kokoro }, "Piper".takeIf { piper }).ifEmpty { listOf("none (using the system voice)") }.joinToString(", ")}" +
                (if (ttsName != "—") " · last reply: $ttsName" else ""),
            color = TextDim, fontSize = 12.sp,
        )
        // Kokoro English voices (a/b = US/UK, f/m = female/male).
        var open by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { open = true }, enabled = kokoro, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Kokoro voice: ${p.kokoroVoice}", color = if (kokoro) TextPrimary else TextDim)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = CardBg) {
                VoiceConfig.KOKORO_VOICES.filter { it.take(2) in setOf("af", "am", "bf", "bm") }.forEach { v ->
                    DropdownMenuItem(text = { Text(v, color = if (v == p.kokoroVoice) Cyan else TextPrimary) }, onClick = {
                        prefs.setKokoroVoice(v)
                        open = false
                    })
                }
            }
        }
        val hasCloud = BuildConfig.SAHU_CLOUD_URL.isNotBlank()
        SwitchRow(
            "Premium cloud voice (ElevenLabs)",
            if (hasCloud) "When online, Sahu's replies are sent to ElevenLabs to be spoken. Uses the offline voice when offline or over today's limit." else "Not available in this build.",
            p.premiumVoice, enabled = hasCloud,
        ) { prefs.setPremiumVoice(it) }
        var speed by remember { mutableFloatStateOf(p.speechSpeed) }
        Text("Speed: ${"%.1f".format(Locale.US, speed)}×", color = TextSecondary, fontSize = 13.sp)
        Slider(
            value = speed, onValueChange = { speed = it }, onValueChangeFinished = { prefs.setSpeechSpeed(speed) },
            modifier = Modifier.semantics { contentDescription = "Voice speed" },
            valueRange = 0.7f..1.4f, steps = 6, colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan),
        )
    }
}

@Composable
internal fun SpeechSection() {
    val context = LocalContext.current
    val prefs = remember { SahuPrefs.get(context) }
    val p by prefs.state.collectAsState()
    Section("Speech") {
        val engines = listOf(SpeechEngine.AUTO to "Auto (recommended)", SpeechEngine.ANDROID to "Android on-device", SpeechEngine.SHERPA to "sherpa offline")
        ChoiceList(engines, p.speechEngine, prefs::setSpeechEngine)
        Text(
            when (p.speechEngine) {
                SpeechEngine.AUTO -> "Android's English (India) recognizer on this phone when available, otherwise the built-in offline model."
                SpeechEngine.ANDROID -> "Always Android's English (India) recognizer, if this phone has one."
                SpeechEngine.SHERPA -> "Built-in offline model only. Less accurate for Indian English."
            },
            color = TextDim, fontSize = 12.sp,
        )
        OutlinedButton(
            onClick = { android.widget.Toast.makeText(context, if (AndroidSttEngine.downloadLanguage(context)) "English (India) speech download requested" else "Speech language settings not found on this phone", android.widget.Toast.LENGTH_SHORT).show() },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Download English (India) offline speech", color = TextPrimary) }
        SwitchRow(
            "Use Google online speech recognition (your voice audio is sent to Google)",
            "Only used when this phone has no on-device recognizer. Off: the built-in offline model is used instead.",
            p.googleOnlineStt,
        ) { prefs.setGoogleOnlineStt(it) }
    }
}

@Composable
internal fun WakeSection() {
    val context = LocalContext.current
    val prefs = remember { SahuPrefs.get(context) }
    val p by prefs.state.collectAsState()
    val wakeOn by SahuBus.wakeRunning.collectAsState()
    val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    Section("Wake words") {
        SwitchRow(
            "Listen for “Hey Sahu” / “Sahana”",
            if (micOk) "Uses the microphone on this phone only. A notification shows while it's on." else "Allow the microphone first (tap the mic on Home).",
            wakeOn, enabled = micOk,
        ) { WakeService.setWake(context, it) }
        var s by remember { mutableFloatStateOf(p.wakeSensitivity) }
        Text("Sensitivity", color = TextSecondary, fontSize = 13.sp)
        Slider(
            modifier = Modifier.semantics { contentDescription = "Wake word sensitivity" },
            value = s, onValueChange = { s = it }, onValueChangeFinished = { prefs.setWakeSensitivity(s) },
            colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan),
        )
        Row { Text("Strict", color = TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f)); Text("Eager", color = TextDim, fontSize = 12.sp) }
        Text("Applies the next time wake listening starts. Eager hears you more easily but may wake by mistake.", color = TextDim, fontSize = 12.sp)
    }
}

@Composable
internal fun StorageSection() {
    val context = LocalContext.current
    val prefs = remember { SahuPrefs.get(context) }
    val p by prefs.state.collectAsState()
    val free = remember { runCatching { StatFs(ModelManager.dir(context).path).availableBytes }.getOrDefault(0L) }
    Section("Storage") {
        Text("Free space: ${gb(free)}", color = TextDim, fontSize = 12.sp)
        ModelCatalog.ALL.forEach { ModelRow(it) }
        SwitchRow("Download on mobile data", "Off: model downloads wait for Wi-Fi.", p.downloadOnMobileData) { prefs.setDownloadOnMobileData(it) }
        if (BuildConfig.DEBUG) {
            Text(
                "Debug: you can also copy models with adb into\n${ModelManager.dir(context).absolutePath}/",
                color = TextDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
internal fun ModelRow(e: ModelCatalog.Entry) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val work by remember(e.id) { ModelManager.work(context, e) }.collectAsState(initial = null)
    var refresh by remember { mutableStateOf(0) }
    val revision by ModelManager.revision.collectAsState()
    val installed by produceState(false, work?.state, refresh, revision) { value = withContext(Dispatchers.IO) { ModelManager.isInstalled(context, e) } }
    val size by produceState(0L, installed) { value = if (installed) withContext(Dispatchers.IO) { ModelManager.sizeOnDisk(context, e) } else 0L }
    val partial by produceState(0L, work?.state, refresh, revision) { value = withContext(Dispatchers.IO) { java.io.File(ModelManager.dir(context), "${e.id}.part").length() } }
    var confirmDelete by remember { mutableStateOf(false) }
    val configured = ModelCatalog.isConfigured(e)

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(e.title, color = TextPrimary, fontSize = 15.sp)
        val w = work
        when {
            installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Installed · ${gb(size)}", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = Red) }
            }
            w != null && w.state == WorkInfo.State.RUNNING -> {
                val done = w.progress.getLong(ModelDownloadWorker.KEY_DONE, 0)
                val total = w.progress.getLong(ModelDownloadWorker.KEY_TOTAL, 0)
                if (total > 0) LinearProgressIndicator(progress = { done.toFloat() / total }, color = Cyan, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(color = Cyan, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text((w.progress.getString(ModelDownloadWorker.KEY_PHASE) ?: "Downloading") + " · " + (if (total > 0) "${done * 100 / total}% · ${gb(done)} of ${gb(total)}" else "Starting…"), color = TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { ModelManager.cancel(context, e) }) { Text("Cancel", color = TextSecondary) }
                }
            }
            w != null && (w.state == WorkInfo.State.ENQUEUED || w.state == WorkInfo.State.BLOCKED) -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (w.runAttemptCount > 0) "Connection interrupted · waiting for network / automatic retry…" else "Waiting for ${if (SahuPrefs.get(context).state.value.downloadOnMobileData) "a connection" else "Wi-Fi"}…", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { ModelManager.cancel(context, e) }) { Text("Cancel", color = TextSecondary) }
            }
            !configured -> Text("Not downloadable in this build yet (no download link configured).", color = TextDim, fontSize = 13.sp)
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                val failed = w?.state == WorkInfo.State.FAILED
                Text(
                    if (failed) w.outputData.getString(ModelDownloadWorker.KEY_ERROR) ?: "Download failed" else "About ${gb(e.downloadBytes)}",
                    color = if (failed) Red else TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { ModelManager.download(context, e) }) { Text(if (failed) "Retry" else if (w?.state == WorkInfo.State.CANCELLED && partial > 0) "Resume download" else "Download", color = Cyan) }
            }
        }
    }
    if (!installed && partial > 0 && work?.state?.isFinished != false) {
        TextButton(onClick = { scope.launch { ModelManager.delete(context, e); refresh++ } }) { Text("Delete partial download (${gb(partial)})", color = Red) }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false }, containerColor = CardBg,
            title = { Text("Delete ${e.title}?", color = TextPrimary) },
            text = { Text("Frees ${gb(size)}. You can download it again later.", color = TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { ModelManager.delete(context, e); refresh++ }
                }) { Text("Delete", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = TextSecondary) } },
        )
    }
}

@Composable
internal fun PrivacyActions(onAllDeleted: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = try {
                val json = MemoryStore.get(context).exportJson()
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) } }
                true
            } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { false }
            SahuBus.notice.value = if (ok) "Memories exported" else "Export failed"
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = { export.launch("heysahu-memories.json") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
            Text("Export memories", color = TextPrimary)
        }
        OutlinedButton(onClick = { confirm = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
            Text("Delete all data", color = Red)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false }, containerColor = CardBg,
            title = { Text("Delete all data?", color = TextPrimary) },
            text = {
                Text(
                    "Deletes all memories, chats, settings and saved cloud keys from this phone, and turns wake listening off. " +
                        "Downloaded models are kept (delete them in Storage). This can't be undone.",
                    color = TextSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch { DataReset.deleteAll(context); onAllDeleted() }
                }) { Text("Delete everything", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel", color = TextSecondary) } },
        )
    }
}

@Composable
internal fun AboutSection(onLicenses: () -> Unit) {
    Section("About") {
        Text("HeySahu ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})${if (BuildConfig.DEBUG) " · debug" else ""}", color = TextPrimary, fontSize = 15.sp)
        Text("Created by Vamsi Krishna.", color = TextDim, fontSize = 12.sp)
        OutlinedButton(onClick = onLicenses, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open-source licenses", color = TextPrimary) }
    }
}

private data class License(val name: String, val license: String, val url: String, val note: String = "")

private val LICENSES = listOf(
    License("sherpa-onnx", "Apache License 2.0", "https://github.com/k2-fsa/sherpa-onnx", "Speech recognition, wake words, voices"),
    License("ONNX Runtime", "MIT License", "https://github.com/microsoft/onnxruntime", "Inside sherpa-onnx"),
    License("eSpeak NG data", "GNU GPL v3", "https://github.com/espeak-ng/espeak-ng", "Pronunciation data used by Kokoro and Piper voices"),
    License("LiteRT-LM", "Apache License 2.0", "https://github.com/google-ai-edge/LiteRT-LM", "On-device language model runtime"),
    License("Gemma 4 E2B", "Apache License 2.0 (per model card); Gemma terms", "https://ai.google.dev/gemma/terms", "Model card: huggingface.co/litert-community/gemma-4-E2B-it-litert-lm"),
    License("Kokoro-82M", "Apache License 2.0", "https://huggingface.co/hexgrad/Kokoro-82M", "Natural voice"),
    License("Piper voice “amy”", "See model card", "https://github.com/MycroftAI/mimic3-voices", "Light voice; Piper engine is MIT"),
    License("Streaming Zipformer (icefall)", "Apache License 2.0", "https://huggingface.co/desh2608/icefall-asr-librispeech-pruned-transducer-stateless7-streaming-small", "Speech recognition model"),
    License("Zipformer keyword spotter", "Apache License 2.0", "https://github.com/k2-fsa/sherpa-onnx/releases/tag/kws-models", "Wake word model"),
    License("Silero VAD", "MIT License", "https://github.com/snakers4/silero-vad", "End-of-speech detection"),
    License("Jetpack Compose & AndroidX", "Apache License 2.0", "https://developer.android.com/jetpack/androidx", "Room, WorkManager, Activity, Lifecycle, Core, SplashScreen"),
    License("Kotlin & kotlinx.coroutines", "Apache License 2.0", "https://github.com/JetBrains/kotlin"),
    License("Gson", "Apache License 2.0", "https://github.com/google/gson", "Used by LiteRT-LM"),
    License("Nunito font", "SIL Open Font License 1.1", "asset:licenses/OFL-Nunito.txt"),
)

@Composable
internal fun LicensesScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var showText by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
            Text("Open-source licenses", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LICENSES) { l ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClickLabel = "Open license") {
                            if (l.url.startsWith("asset:")) {
                                showText = runCatching { context.assets.open(l.url.removePrefix("asset:")).bufferedReader().use { it.readText() } }.getOrNull()
                            } else {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l.url))) }
                            }
                        }
                        .padding(vertical = 8.dp),
                ) {
                    Text(l.name, color = TextPrimary, fontSize = 15.sp)
                    Text(l.license, color = Cyan, fontSize = 13.sp)
                    if (l.note.isNotEmpty()) Text(l.note, color = TextDim, fontSize = 12.sp)
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    showText?.let { text ->
        AlertDialog(
            onDismissRequest = { showText = null }, containerColor = CardBg,
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(text, color = TextSecondary, fontSize = 12.sp) } },
            confirmButton = { TextButton(onClick = { showText = null }) { Text("Close", color = Cyan) } },
        )
    }
}

internal fun gb(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(Locale.US, bytes / 1e9)
    bytes >= 1_000_000 -> "%.0f MB".format(Locale.US, bytes / 1e6)
    else -> "%.0f KB".format(Locale.US, bytes / 1e3)
}

/** Wrapping labels and full-width 48dp targets remain usable at large system font sizes. */
@Composable
internal fun <T> ChoiceList(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column {
        options.forEach { (value, label) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(selected == value, role = Role.RadioButton, onClick = { onSelect(value) }),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected == value, onClick = null)
                Text(label, color = TextPrimary, modifier = Modifier.weight(1f).padding(start = 8.dp))
            }
        }
    }
}
