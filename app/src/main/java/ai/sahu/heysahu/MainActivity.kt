package ai.sahu.heysahu

import android.graphics.Color
import android.os.Bundle
import ai.sahu.heysahu.core.SahuLog as Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import ai.sahu.heysahu.brain.Brains
import ai.sahu.heysahu.core.AppState
import ai.sahu.heysahu.ui.CoreScreen
import ai.sahu.heysahu.voice.VoiceModels
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen() // system splash until the first frame; the Compose intro takes over from there
        super.onCreate(savedInstanceState)
        // Edge-to-edge on every API level: the intro can then line the robot up with the splash icon exactly.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        // Warm everything up while the intro plays; nothing waits on these. All are no-ops once loaded.
        VoiceModels.tts(applicationContext) // main thread; Kokoro/Piper load on their own thread
        thread(name = "sahu-preload") {
            // Failures here (missing/corrupt model, native load error) are logged; the pipeline retries and reports them.
            runCatching { VoiceModels.asr(applicationContext) }.onFailure { Log.e("SahuVoice", "ASR preload failed", it) }
            Brains.preload(applicationContext) // Gemma (FULL_LOCAL only); keeps loading after the intro ends
        }
        setContent { CoreScreen() }
    }

    override fun onStart() {
        super.onStart()
        AppState.setForeground(this, true)
    }

    override fun onStop() {
        AppState.setForeground(this, false)
        super.onStop()
    }
}
