package ai.sahu.heysahu

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import ai.sahu.heysahu.brain.Brains
import ai.sahu.heysahu.ui.CoreScreen
import ai.sahu.heysahu.voice.VoiceModels
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen() // system splash until the first frame; the Compose intro takes over from there
        super.onCreate(savedInstanceState)
        // Warm everything up while the intro plays; nothing waits on these. All are no-ops once loaded.
        VoiceModels.tts(applicationContext) // main thread; Kokoro/Piper load on their own thread
        thread(name = "sahu-preload") {
            VoiceModels.asr(applicationContext) // first, so the first tap doesn't lose words
            Brains.preload(applicationContext) // Gemma (FULL_LOCAL only); keeps loading after the intro ends
        }
        setContent { CoreScreen() }
    }
}
