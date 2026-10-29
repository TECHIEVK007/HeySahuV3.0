package ai.sahu.heysahu.ui

import ai.sahu.heysahu.brain.BrainHelp
import ai.sahu.heysahu.core.DeviceProfile
import ai.sahu.heysahu.wake.WakeDetection
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** No debug implementations, labels or clipboard/share actions are compiled into release. */
@Composable internal fun DebugMenu(profile: DeviceProfile, lastWake: WakeDetection?, ttsName: String, onDebugCycle: () -> Unit, modifier: Modifier) = Unit
@Composable internal fun DebugBrainCommand(help: BrainHelp) = Unit
@Composable internal fun DebugCopyCommand(help: BrainHelp) = Unit

@Composable internal fun DebugOnboardingDiagnostics() = Unit
