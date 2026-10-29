package ai.sahu.heysahu.ui

import ai.sahu.heysahu.brain.BrainMode
import ai.sahu.heysahu.brain.CloudProvider
import ai.sahu.heysahu.brain.CloudSettings
import ai.sahu.heysahu.core.BrainTier
import ai.sahu.heysahu.core.DeviceProfile
import ai.sahu.heysahu.core.SahuPrefs
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Brain settings: mode, cloud providers (keys encrypted on device), memory sharing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { CloudSettings.get(context) }
    val prefs by settings.state.collectAsState()
    val tier = remember { DeviceProfile.read(context).tier }
    var showLicenses by remember { mutableStateOf(false) }
    if (showLicenses) return LicensesScreen(onClose = { showLicenses = false })
    BackHandler(onBack = onClose)

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
                Text("Settings", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }

            Section("Brain") {
                Text(
                    if (tier == BrainTier.FULL_LOCAL) "This phone can run Gemma on device." else "This phone can't run the on-device brain; chat needs a cloud brain. Device actions always work.",
                    color = TextSecondary, fontSize = 13.sp,
                )
                val modes = listOf(BrainMode.ON_DEVICE to "On device", BrainMode.AUTO to "Auto", BrainMode.CLOUD_ONLY to "Cloud only")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, (mode, label) ->
                        SegmentedButton(
                            selected = prefs.mode == mode,
                            onClick = { settings.setMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                            colors = segmentColors(),
                        ) { Text(label, fontSize = 13.sp) }
                    }
                }
                Text(
                    when (prefs.mode) {
                        BrainMode.ON_DEVICE -> "Only Gemma on this phone. Nothing is sent anywhere."
                        BrainMode.AUTO -> "Gemma on this phone, unless you pick a default cloud brain below and you're online."
                        BrainMode.CLOUD_ONLY -> "Your cloud brain when online; Gemma if the cloud fails and this phone can run it."
                    },
                    color = TextDim, fontSize = 12.sp,
                )
                Text("Default cloud brain", color = TextSecondary, fontSize = 13.sp)
                val defaults = listOf(null to "None", CloudProvider.OPENROUTER to "OpenRouter", CloudProvider.SAHU_CLOUD to "Sahu Cloud")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    defaults.forEachIndexed { i, (p, label) ->
                        SegmentedButton(
                            selected = prefs.cloudDefault == p,
                            onClick = { settings.setCloudDefault(p) },
                            shape = SegmentedButtonDefaults.itemShape(i, defaults.size),
                            colors = segmentColors(),
                        ) { Text(label, fontSize = 13.sp) }
                    }
                }
            }

            Section("OpenRouter") {
                Text("Free models only: the model ID must end in “:free”. Sahu never switches to a paid model.", color = TextDim, fontSize = 12.sp)
                var model by remember { mutableStateOf(prefs.openRouterModel) }
                Field("Model ID", model, placeholder = "provider/model-name:free",
                    error = if (model.isNotBlank() && !CloudProvider.isFreeOpenRouterModel(model)) "Must be a :free model ID" else null) {
                    model = it
                    settings.setOpenRouterModel(it)
                }
                SecretField("API key", prefs.openRouterKeyHint, onSave = { settings.saveSecret(CloudProvider.OPENROUTER, it) }) {
                    settings.removeSecret(CloudProvider.OPENROUTER)
                }
            }

            Section("Sahu Cloud") {
                Text("Your own OpenAI-compatible server.", color = TextDim, fontSize = 12.sp)
                var url by remember { mutableStateOf(prefs.sahuUrl) }
                Field("Base URL", url, placeholder = "https://example.com/v1",
                    error = if (url.isNotBlank() && !CloudProvider.isValidBaseUrl(url)) "Use an https:// URL" else null) {
                    url = it
                    settings.setSahuUrl(it)
                }
                var model by remember { mutableStateOf(prefs.sahuModel) }
                Field("Model", model, placeholder = "model name") {
                    model = it
                    settings.setSahuModel(it)
                }
                SecretField("Access token", prefs.sahuTokenHint, onSave = { settings.saveSecret(CloudProvider.SAHU_CLOUD, it) }) {
                    settings.removeSecret(CloudProvider.SAHU_CLOUD)
                }
            }

            VoiceSection()
            WakeSection()

            Section("Conversation") {
                val followUp by remember { SahuPrefs.get(context) }.followUp.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Follow-up listening", color = TextPrimary, fontSize = 15.sp)
                        Text("After Sahu speaks, keep listening for 5 seconds so you can reply without the wake word.", color = TextDim, fontSize = 12.sp)
                    }
                    Switch(
                        checked = followUp,
                        onCheckedChange = { SahuPrefs.get(context).setFollowUp(it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Cyan, checkedThumbColor = Bg),
                    )
                }
            }

            Section("Privacy") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Share memories with cloud", color = TextPrimary, fontSize = 15.sp)
                        Text("When off, remembered facts are never sent to a cloud brain.", color = TextDim, fontSize = 12.sp)
                    }
                    Switch(
                        checked = prefs.shareMemories,
                        onCheckedChange = settings::setShareMemories,
                        colors = SwitchDefaults.colors(checkedTrackColor = Cyan, checkedThumbColor = Bg),
                    )
                }
                Text(
                    "Audio never leaves this phone. A cloud brain only receives the text of your request, the recent conversation and Sahu's persona. Keys are encrypted with Android Keystore.",
                    color = TextDim, fontSize = 12.sp,
                )
                PrivacyActions(onAllDeleted = onClose)
            }

            StorageSection()
            AboutSection(onLicenses = { showLicenses = true })
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun segmentColors() = SegmentedButtonDefaults.colors(
    activeContainerColor = Cyan.copy(alpha = 0.18f), activeContentColor = TextPrimary, activeBorderColor = Cyan,
    inactiveContainerColor = CardBg, inactiveContentColor = TextSecondary, inactiveBorderColor = CardOutline,
)

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardBg)
            .border(1.dp, CardOutline, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = Cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun Field(label: String, value: String, placeholder: String, error: String? = null, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { Text(label) }, placeholder = { Text(placeholder, color = TextDim) },
        isError = error != null, supportingText = error?.let { { Text(it) } },
        colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
    )
}

/** Once saved, a secret is only ever shown as "••••" + its last 4 characters. */
@Composable
private fun SecretField(label: String, savedHint: String?, onSave: (String) -> Unit, onRemove: () -> Unit) {
    if (savedHint != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$label saved  $savedHint", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onRemove) { Text("Remove key", color = Red) }
        }
        return
    }
    var value by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value, onValueChange = { value = it }, singleLine = true,
            label = { Text(label) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            colors = fieldColors(), modifier = Modifier.weight(1f),
        )
        TextButton(enabled = value.isNotBlank(), onClick = {
            onSave(value)
            value = ""
        }) { Text("Save", color = if (value.isNotBlank()) Cyan else TextDim) }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Cyan, unfocusedBorderColor = CardOutline,
    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary, cursorColor = Cyan,
    focusedLabelColor = Cyan, unfocusedLabelColor = TextDim,
)
