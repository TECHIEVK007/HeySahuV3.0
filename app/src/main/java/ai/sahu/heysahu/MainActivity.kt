package ai.sahu.heysahu

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ai.sahu.heysahu.ui.CoreScreen
import ai.sahu.heysahu.voice.VoiceModels
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Load ASR before the first tap so no words are lost to model loading. No-op if already loaded.
        thread(name = "sahu-asr-preload") { VoiceModels.asr(applicationContext) }
        setContent { CoreScreen() }
    }
}
